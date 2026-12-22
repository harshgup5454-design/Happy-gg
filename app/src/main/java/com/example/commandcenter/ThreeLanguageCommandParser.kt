package com.example.commandcenter

import com.example.data.GameProfile
import com.example.data.GameProfilesRepository
import java.util.Locale

/**
 * Safe, offline-first, deterministic Three-Language Command Understanding Engine.
 *
 * Supports:
 * - Java-style syntax: `ZeroX.workWithGameBooster("Free Fire"); ZeroX.execute();`
 * - Python-style syntax: `zerox.work_with_game_booster("Free Fire")`
 * - Normal English: "Prepare my phone for Free Fire with maximum stability and thermal protection."
 *
 * Security contract:
 * - Zero reflection, zero dynamic eval, zero shell/ProcessBuilder execution.
 * - Rejects root, Shizuku, force-stop, overclock, or thermal-bypass commands safely.
 */
object ThreeLanguageCommandParser {

    private const val MAX_INPUT_LENGTH = 2000
    private const val MAX_STATEMENTS = 16

    private val unsafeSystemTokens = listOf(
        "runtime.getruntime", "processbuilder", "os.system", "subprocess",
        "shizuku", "su ", "/system/bin", "am force-stop", "killall",
        "overclock", "undervolt", "disable thermal", "bypass thermal",
        "turn off thermal", "root access", "magisk", "eval(", "exec(",
        "__import__", "import java.", "import android.", "reflection"
    )

    private val builtInGameAliases: Map<String, List<String>> = mapOf(
        "Free Fire MAX" to listOf("free fire max", "free fire", "ff max", "ffm", "ff"),
        "BGMI / PUBG Mobile" to listOf("bgmi", "pubg mobile", "pubg", "battlegrounds mobile"),
        "Call of Duty: Mobile" to listOf("call of duty mobile", "call of duty", "cod mobile", "codm", "cod"),
        "Genshin Impact" to listOf("genshin impact", "genshin"),
        "Mobile Legends: Bang Bang" to listOf("mobile legends", "mlbb"),
        "Asphalt 9: Legends" to listOf("asphalt 9", "asphalt legends", "asphalt")
    )

    fun detectLanguage(rawInput: String): CommandInputLanguage {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return CommandInputLanguage.ENGLISH_NATURAL

        val hasJavaPrefix = Regex("""\bZeroX\s*\.""").containsMatchIn(trimmed)
        val hasPythonPrefix = Regex("""\bzerox\s*\.""").containsMatchIn(trimmed)
        val hasJavaCommentOrSemi = trimmed.contains("//") ||
            (trimmed.contains(";") && (hasJavaPrefix || Regex("""\b(true|false)\b""").containsMatchIn(trimmed)))
        val hasPythonCommentOrBool = trimmed.contains("#") ||
            Regex("""\b(True|False|None)\b""").containsMatchIn(trimmed)

        return when {
            hasJavaPrefix && !hasPythonPrefix -> CommandInputLanguage.JAVA_SYNTAX
            hasPythonPrefix && !hasJavaPrefix -> CommandInputLanguage.PYTHON_SYNTAX
            hasJavaPrefix && hasJavaCommentOrSemi -> CommandInputLanguage.JAVA_SYNTAX
            hasPythonPrefix && hasPythonCommentOrBool -> CommandInputLanguage.PYTHON_SYNTAX
            trimmed.contains("ZeroX.") -> CommandInputLanguage.JAVA_SYNTAX
            trimmed.contains("zerox.") -> CommandInputLanguage.PYTHON_SYNTAX
            else -> CommandInputLanguage.ENGLISH_NATURAL
        }
    }

    fun parse(
        rawInput: String,
        knownGames: List<GameProfile> = GameProfilesRepository.getDefaultProfiles()
    ): ParsedCommandRequest {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return ParsedCommandRequest(
                rawInput = rawInput,
                language = CommandInputLanguage.UNKNOWN,
                operations = emptyList(),
                primaryIntent = CommandIntentType.UNSUPPORTED_OPERATION,
                syntaxErrors = listOf("Enter a Java-style command, Python-style command, or ordinary English goal."),
                ambiguities = listOf("Input is empty."),
                clarificationOptions = listOf(
                    "zerox.work_with_game_booster(\"Free Fire\")",
                    "ZeroX.analyzeDevice();",
                    "Prepare my phone for Free Fire with maximum stability"
                )
            )
        }

        if (trimmed.length > MAX_INPUT_LENGTH) {
            return ParsedCommandRequest(
                rawInput = rawInput,
                language = detectLanguage(trimmed),
                operations = emptyList(),
                primaryIntent = CommandIntentType.UNSUPPORTED_OPERATION,
                syntaxErrors = listOf("Command exceeds maximum safe input length ($MAX_INPUT_LENGTH characters).")
            )
        }

        val lower = trimmed.lowercase(Locale.US)
        val unsafeHit = unsafeSystemTokens.firstOrNull { lower.contains(it) }
        if (unsafeHit != null) {
            return ParsedCommandRequest(
                rawInput = rawInput,
                language = detectLanguage(trimmed),
                operations = listOf(
                    StructuredCommandOperation(
                        intent = CommandIntentType.UNSUPPORTED_OPERATION,
                        rawStatement = trimmed,
                        unsupportedReason = "Rejected unsafe or restricted operation matching '$unsafeHit'. ZeroX Command Center never executes shell commands, root/Shizuku calls, force-stops, overclocks, or thermal bypasses."
                    )
                ),
                primaryIntent = CommandIntentType.UNSUPPORTED_OPERATION,
                unsupportedReasons = listOf(
                    "Restricted operation '$unsafeHit' is not supported or permitted under standard Android safety rules."
                )
            )
        }

        val language = detectLanguage(trimmed)
        return when (language) {
            CommandInputLanguage.JAVA_SYNTAX -> parseCodeSyntax(
                rawInput = trimmed,
                language = CommandInputLanguage.JAVA_SYNTAX,
                knownGames = knownGames
            )
            CommandInputLanguage.PYTHON_SYNTAX -> parseCodeSyntax(
                rawInput = trimmed,
                language = CommandInputLanguage.PYTHON_SYNTAX,
                knownGames = knownGames
            )
            CommandInputLanguage.ENGLISH_NATURAL, CommandInputLanguage.UNKNOWN -> parseEnglish(
                rawInput = trimmed,
                knownGames = knownGames
            )
        }
    }

    // =========================================================================
    // SAFE JAVA & PYTHON SYNTAX PARSER
    // =========================================================================

    private fun parseCodeSyntax(
        rawInput: String,
        language: CommandInputLanguage,
        knownGames: List<GameProfile>
    ): ParsedCommandRequest {
        val syntaxErrors = mutableListOf<String>()
        val unsupportedReasons = mutableListOf<String>()
        val operations = mutableListOf<StructuredCommandOperation>()

        val statements = splitCodeStatements(rawInput, language, syntaxErrors)
        if (statements.size > MAX_STATEMENTS) {
            syntaxErrors.add("Too many statements (${statements.size}). Limit is $MAX_STATEMENTS statements per command.")
        }

        statements.take(MAX_STATEMENTS).forEachIndexed { idx, stmt ->
            val lineLabel = "Statement ${idx + 1}"
            val receiverPattern = if (language == CommandInputLanguage.JAVA_SYNTAX) "ZeroX" else "zerox"
            val match = Regex("""^([A-Za-z_][A-Za-z0-9_]*)\.([A-Za-z_][A-Za-z0-9_]*)\((.*)\)$""")
                .matchEntire(stmt)

            if (match == null) {
                syntaxErrors.add(
                    "$lineLabel syntax error in '$stmt'. Expected format: $receiverPattern.methodName(args)"
                )
                return@forEachIndexed
            }

            val receiver = match.groupValues[1]
            val method = match.groupValues[2]
            val argBody = match.groupValues[3].trim()

            if (receiver != receiverPattern) {
                syntaxErrors.add(
                    "$lineLabel receiver '$receiver' is invalid for ${language.label}. Use '$receiverPattern'."
                )
                return@forEachIndexed
            }

            val parsedArgs = parseArgumentList(argBody, language, lineLabel, syntaxErrors) ?: return@forEachIndexed
            val op = mapCodeMethodToOperation(
                method = method,
                args = parsedArgs,
                rawStatement = stmt,
                language = language,
                knownGames = knownGames,
                syntaxErrors = syntaxErrors,
                unsupportedReasons = unsupportedReasons
            )
            if (op != null) {
                operations.add(op)
            }
        }

        if (operations.isEmpty() && syntaxErrors.isEmpty() && unsupportedReasons.isEmpty()) {
            syntaxErrors.add("No valid ${language.label} instructions found.")
        }

        return buildRequestFromOperations(
            rawInput = rawInput,
            language = language,
            operations = operations,
            syntaxErrors = syntaxErrors,
            ambiguities = emptyList(),
            clarificationOptions = emptyList(),
            unsupportedReasons = unsupportedReasons
        )
    }

    private fun splitCodeStatements(
        raw: String,
        language: CommandInputLanguage,
        syntaxErrors: MutableList<String>
    ): List<String> {
        val cleanedLines = raw.lines().mapNotNull { line ->
            val stripped = stripCommentsOutsideQuotes(line, language).trim()
            stripped.takeIf { it.isNotEmpty() }
        }
        val joined = cleanedLines.joinToString("\n")
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        var parenDepth = 0
        var escape = false

        for (ch in joined) {
            if (escape) {
                current.append(ch)
                escape = false
                continue
            }
            if (ch == '\\' && (inSingle || inDouble)) {
                current.append(ch)
                escape = true
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                current.append(ch)
                continue
            }
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                current.append(ch)
                continue
            }
            if (!inSingle && !inDouble) {
                when (ch) {
                    '(' -> {
                        parenDepth++
                        current.append(ch)
                    }
                    ')' -> {
                        parenDepth--
                        if (parenDepth < 0) {
                            syntaxErrors.add("Unmatched closing parenthesis ')'.")
                            return emptyList()
                        }
                        current.append(ch)
                    }
                    ';', '\n' -> {
                        if (parenDepth == 0) {
                            val item = current.toString().trim()
                            if (item.isNotEmpty()) result.add(item)
                            current.clear()
                        } else if (ch == '\n') {
                            current.append(' ')
                        } else {
                            current.append(ch)
                        }
                    }
                    else -> current.append(ch)
                }
            } else {
                current.append(ch)
            }
        }

        if (inSingle || inDouble) {
            syntaxErrors.add("Unclosed string literal quote.")
        }
        if (parenDepth != 0) {
            syntaxErrors.add("Unclosed parenthesis '('.")
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) result.add(tail)
        return result
    }

    private fun stripCommentsOutsideQuotes(line: String, language: CommandInputLanguage): String {
        var inSingle = false
        var inDouble = false
        var escape = false
        for (i in line.indices) {
            val ch = line[i]
            if (escape) {
                escape = false
                continue
            }
            if (ch == '\\' && (inSingle || inDouble)) {
                escape = true
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                continue
            }
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                continue
            }
            if (!inSingle && !inDouble) {
                if (language == CommandInputLanguage.PYTHON_SYNTAX && ch == '#') {
                    return line.substring(0, i)
                }
                if (language == CommandInputLanguage.JAVA_SYNTAX && ch == '/' && i + 1 < line.length && line[i + 1] == '/') {
                    return line.substring(0, i)
                }
            }
        }
        return line
    }

    private data class ParsedArg(
        val name: String? = null,
        val stringVal: String? = null,
        val boolVal: Boolean? = null,
        val intVal: Int? = null,
        val rawToken: String
    )

    private fun parseArgumentList(
        argBody: String,
        language: CommandInputLanguage,
        lineLabel: String,
        syntaxErrors: MutableList<String>
    ): List<ParsedArg>? {
        if (argBody.isBlank()) return emptyList()

        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var inSingle = false
        var inDouble = false
        var escape = false
        for (ch in argBody) {
            if (escape) {
                sb.append(ch)
                escape = false
                continue
            }
            if (ch == '\\' && (inSingle || inDouble)) {
                sb.append(ch)
                escape = true
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                sb.append(ch)
            } else if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                sb.append(ch)
            } else if (ch == ',' && !inSingle && !inDouble) {
                tokens.add(sb.toString().trim())
                sb.clear()
            } else {
                sb.append(ch)
            }
        }
        val last = sb.toString().trim()
        if (last.isNotEmpty()) tokens.add(last)

        val parsed = mutableListOf<ParsedArg>()
        for (rawTok in tokens) {
            val eqIdx = findAssignmentOutsideQuotes(rawTok)
            val argName = if (eqIdx > 0 && language == CommandInputLanguage.PYTHON_SYNTAX) {
                rawTok.substring(0, eqIdx).trim()
            } else if (eqIdx > 0) {
                syntaxErrors.add("$lineLabel named argument syntax '$rawTok' is only valid in Python syntax.")
                return null
            } else null

            val valueTok = if (eqIdx > 0) rawTok.substring(eqIdx + 1).trim() else rawTok
            when {
                (valueTok.startsWith("\"") && valueTok.endsWith("\"") && valueTok.length >= 2) ||
                    (language == CommandInputLanguage.PYTHON_SYNTAX && valueTok.startsWith("'") && valueTok.endsWith("'") && valueTok.length >= 2) -> {
                    val unquoted = valueTok.substring(1, valueTok.length - 1)
                    parsed.add(ParsedArg(name = argName, stringVal = unquoted, rawToken = valueTok))
                }
                language == CommandInputLanguage.JAVA_SYNTAX && (valueTok == "true" || valueTok == "false") -> {
                    parsed.add(ParsedArg(name = argName, boolVal = (valueTok == "true"), rawToken = valueTok))
                }
                language == CommandInputLanguage.PYTHON_SYNTAX && (valueTok == "True" || valueTok == "False") -> {
                    parsed.add(ParsedArg(name = argName, boolVal = (valueTok == "True"), rawToken = valueTok))
                }
                language == CommandInputLanguage.JAVA_SYNTAX && (valueTok == "True" || valueTok == "False") -> {
                    syntaxErrors.add("$lineLabel uses Python boolean '$valueTok'; Java syntax expects 'true' or 'false'.")
                    return null
                }
                language == CommandInputLanguage.PYTHON_SYNTAX && (valueTok == "true" || valueTok == "false") -> {
                    syntaxErrors.add("$lineLabel uses Java boolean '$valueTok'; Python syntax expects 'True' or 'False'.")
                    return null
                }
                valueTok.toIntOrNull() != null -> {
                    parsed.add(ParsedArg(name = argName, intVal = valueTok.toInt(), rawToken = valueTok))
                }
                else -> {
                    syntaxErrors.add("$lineLabel contains unrecognized argument '$valueTok'. Strings must be quoted.")
                    return null
                }
            }
        }
        return parsed
    }

    private fun findAssignmentOutsideQuotes(token: String): Int {
        var inSingle = false
        var inDouble = false
        for (i in token.indices) {
            when (token[i]) {
                '"' -> if (!inSingle) inDouble = !inDouble
                '\'' -> if (!inDouble) inSingle = !inSingle
                '=' -> if (!inSingle && !inDouble) return i
            }
        }
        return -1
    }

    private fun mapCodeMethodToOperation(
        method: String,
        args: List<ParsedArg>,
        rawStatement: String,
        language: CommandInputLanguage,
        knownGames: List<GameProfile>,
        syntaxErrors: MutableList<String>,
        unsupportedReasons: MutableList<String>
    ): StructuredCommandOperation? {
        val canonicalMethod = method.replace("_", "").lowercase(Locale.US)

        return when (canonicalMethod) {
            "workwithgamebooster", "preparegame", "boostgame" -> {
                val gameArg = args.firstOrNull { it.name == null || it.name == "game" }?.stringVal
                if (gameArg.isNullOrBlank()) {
                    syntaxErrors.add("'$method' requires a quoted game name, e.g. \"Free Fire\".")
                    null
                } else {
                    val resolved = resolveGameQuery(gameArg, knownGames) ?: gameArg
                    StructuredCommandOperation(
                        intent = CommandIntentType.WORK_WITH_GAME_BOOSTER,
                        rawStatement = rawStatement,
                        targetGameQuery = resolved
                    )
                }
            }
            "setmode", "setoperatingmode" -> {
                val rawMode = args.firstOrNull()?.stringVal
                val mode = parseOperatingModeToken(rawMode)
                if (mode == null) {
                    syntaxErrors.add(
                        "'$method' requires one of: MAXIMUM_EFFICIENCY, BALANCED, MAXIMUM_STABILITY, SMART_ADAPTIVE."
                    )
                    null
                } else {
                    StructuredCommandOperation(
                        intent = CommandIntentType.SET_OPERATING_MODE,
                        rawStatement = rawStatement,
                        operatingMode = mode
                    )
                }
            }
            "enablethermalguard", "setthermalguard" -> {
                val enabled = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.ENABLE_THERMAL_GUARD,
                    rawStatement = rawStatement,
                    boolArg = enabled
                )
            }
            "enablebatteryguard", "setbatteryguard" -> {
                val enabled = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.ENABLE_BATTERY_GUARD,
                    rawStatement = rawStatement,
                    boolArg = enabled
                )
            }
            "enablelowendmode", "setlowendmode" -> {
                val enabled = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.SET_LOW_END_MODE,
                    rawStatement = rawStatement,
                    boolArg = enabled
                )
            }
            "analyzedevice", "rundiagnostics", "rundeviceiq", "checkcapabilities" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.ANALYZE_DEVICE,
                    rawStatement = rawStatement
                )
            }
            "inspectfps", "checkfps", "checkfpsintelligence" -> {
                val gameArg = args.firstOrNull()?.stringVal?.let { resolveGameQuery(it, knownGames) ?: it }
                StructuredCommandOperation(
                    intent = CommandIntentType.INSPECT_FPS_INTELLIGENCE,
                    rawStatement = rawStatement,
                    targetGameQuery = gameArg
                )
            }
            "checknetwork", "runnetworkcheck", "testping", "networkdiagnostics" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.RUN_NETWORK_DIAGNOSTICS,
                    rawStatement = rawStatement
                )
            }
            "setdnd", "enablednd", "quietnotifications" -> {
                val enabled = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.CONFIGURE_DISPLAY,
                    rawStatement = rawStatement,
                    boolArg = enabled,
                    stringArg = "dnd"
                )
            }
            "setscreentimeout", "settimeout" -> {
                val sec = args.firstOrNull()?.intVal
                if (sec == null || sec <= 0) {
                    syntaxErrors.add("'$method' requires a positive timeout in seconds (e.g. 300).")
                    null
                } else {
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = rawStatement,
                        intArg = sec,
                        stringArg = "timeout"
                    )
                }
            }
            "setbrightness" -> {
                val level = args.firstOrNull()?.intVal
                if (level == null || level !in 1..255) {
                    syntaxErrors.add("'$method' requires a brightness level from 1 to 255.")
                    null
                } else {
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = rawStatement,
                        intArg = level,
                        stringArg = "brightness"
                    )
                }
            }
            "setautorotatelock", "lockrotation" -> {
                val locked = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.CONFIGURE_DISPLAY,
                    rawStatement = rawStatement,
                    boolArg = locked,
                    stringArg = "rotate_lock"
                )
            }
            "setnohudmode", "usenohud" -> {
                val noHud = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.CONFIGURE_HUD,
                    rawStatement = rawStatement,
                    boolArg = noHud
                )
            }
            "showoverlay", "enablehud" -> {
                val showHud = args.firstOrNull()?.boolVal ?: true
                StructuredCommandOperation(
                    intent = CommandIntentType.CONFIGURE_HUD,
                    rawStatement = rawStatement,
                    boolArg = !showHud
                )
            }
            "reducebackgroundwork", "applypowerefficiency", "pausebackgroundwork" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.APPLY_POWER_EFFICIENCY,
                    rawStatement = rawStatement,
                    boolArg = true
                )
            }
            "startsession", "startgamingsession" -> {
                val gameArg = args.firstOrNull()?.stringVal?.let { resolveGameQuery(it, knownGames) ?: it }
                StructuredCommandOperation(
                    intent = CommandIntentType.START_SESSION,
                    rawStatement = rawStatement,
                    targetGameQuery = gameArg
                )
            }
            "endsession", "restoresettings", "restore" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.RESTORE_AND_END_SESSION,
                    rawStatement = rawStatement
                )
            }
            "opencleanupguide", "cleanup", "cleanupguide" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.SHOW_CLEANUP_GUIDE,
                    rawStatement = rawStatement
                )
            }
            "showreports", "openreports", "performancereports" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.SHOW_REPORTS,
                    rawStatement = rawStatement
                )
            }
            "saveconfig", "saveconfiguration" -> {
                val name = args.firstOrNull()?.stringVal?.takeIf { it.isNotBlank() } ?: "Saved Preset"
                StructuredCommandOperation(
                    intent = CommandIntentType.SAVE_CONFIGURATION,
                    rawStatement = rawStatement,
                    stringArg = name
                )
            }
            "loadconfig", "applysavedconfig" -> {
                val name = args.firstOrNull()?.stringVal?.takeIf { it.isNotBlank() }
                if (name == null) {
                    syntaxErrors.add("'$method' requires a configuration name string.")
                    null
                } else {
                    StructuredCommandOperation(
                        intent = CommandIntentType.LOAD_CONFIGURATION,
                        rawStatement = rawStatement,
                        stringArg = name
                    )
                }
            }
            "execute", "run", "apply" -> {
                StructuredCommandOperation(
                    intent = CommandIntentType.EXECUTE_PLAN,
                    rawStatement = rawStatement
                )
            }
            "forcestop", "killapps", "overclock", "disablethermal", "modifydeveloperoptions", "setcpuclock" -> {
                val reason = "Operation '$method' is unsupported on unrooted Android devices or violates Android thermal/process safety policy."
                unsupportedReasons.add(reason)
                StructuredCommandOperation(
                    intent = CommandIntentType.UNSUPPORTED_OPERATION,
                    rawStatement = rawStatement,
                    unsupportedReason = reason
                )
            }
            else -> {
                syntaxErrors.add(
                    "Unknown ${language.label} method '$method'. Supported methods include workWithGameBooster / work_with_game_booster, setMode / set_mode, enableThermalGuard / enable_thermal_guard, analyzeDevice / analyze_device, execute()."
                )
                null
            }
        }
    }

    // =========================================================================
    // OFFLINE RULE-BASED NORMAL ENGLISH PARSER
    // =========================================================================

    private fun parseEnglish(
        rawInput: String,
        knownGames: List<GameProfile>
    ): ParsedCommandRequest {
        val lower = rawInput.lowercase(Locale.US)
        val globalGame = resolveGameQuery(rawInput, knownGames)
        val operations = mutableListOf<StructuredCommandOperation>()
        val unsupportedReasons = mutableListOf<String>()

        // Check ambiguous single-token / underspecified prompts first
        val wordTokens = Regex("""[a-z0-9]+""").findAll(lower).map { it.value }.toList()
        val ambiguousSingleWords = setOf("boost", "optimize", "fix", "help", "run", "do", "start", "prepare", "check", "improve")
        if (wordTokens.size <= 2 &&
            globalGame == null &&
            wordTokens.all { it in ambiguousSingleWords || it in setOf("my", "phone", "app", "game", "it", "now", "please") }
        ) {
            return ParsedCommandRequest(
                rawInput = rawInput,
                language = CommandInputLanguage.ENGLISH_NATURAL,
                operations = emptyList(),
                primaryIntent = CommandIntentType.UNSUPPORTED_OPERATION,
                ambiguities = listOf(
                    "Your request '${rawInput.trim()}' is ambiguous. Specify whether you want to analyze device capabilities, prepare for a specific game, switch operating modes, or restore settings."
                ),
                clarificationOptions = listOf(
                    "Analyze my device and inspect thermal & FPS readiness",
                    "Prepare my phone for Free Fire with maximum stability",
                    "Switch to Maximum Efficiency mode and pause background work"
                )
            )
        }

        // Split multi-instruction sentences safely into clauses
        val clauses = rawInput
            .split(Regex("""(?:\.|;|,\s*then\b|\band\b(?=\s+(?:prioritize|reduce|protect|check|inspect|analyze|prepare|enable|disable|set|mute|hide|show|restore|end|open|save|load|lock|unlock|cool|start|launch)))""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(rawInput.trim()) }

        var detectedMode: ZeroXOperatingMode? = null
        var sawBoosterGoal = false
        var sawAnalyze = false

        for (clause in clauses) {
            val c = clause.lowercase(Locale.US)
            val clauseGame = resolveGameQuery(clause, knownGames) ?: globalGame

            // 1. Explicit unsupported requests in natural language
            when {
                c.contains("force stop") || c.contains("force-stop") || c.contains("kill background apps") || c.contains("kill all apps") -> {
                    val reason = "Force-stopping third-party apps is not supported on non-root Android and is avoided by ZeroX."
                    unsupportedReasons.add(reason)
                    operations.add(StructuredCommandOperation(CommandIntentType.UNSUPPORTED_OPERATION, rawStatement = clause, unsupportedReason = reason))
                    continue
                }
                c.contains("overclock") || c.contains("force cpu") || c.contains("force gpu") || c.contains("unlock 120") -> {
                    val reason = "Overclocking or forcing CPU/GPU clock speeds is unsupported without kernel/root privileges and violates thermal safety."
                    unsupportedReasons.add(reason)
                    operations.add(StructuredCommandOperation(CommandIntentType.UNSUPPORTED_OPERATION, rawStatement = clause, unsupportedReason = reason))
                    continue
                }
                c.contains("developer options") && (c.contains("automatically") || c.contains("change") || c.contains("disable animation") || c.contains("set 4x msaa")) && !c.contains("guide") && !c.contains("open") -> {
                    val reason = "Developer Options cannot be modified automatically; ZeroX provides safe manual review in Clean Up Your Phone."
                    unsupportedReasons.add(reason)
                    operations.add(StructuredCommandOperation(CommandIntentType.UNSUPPORTED_OPERATION, rawStatement = clause, unsupportedReason = reason))
                }
            }

            // 2. Operating mode intents
            val clauseMode = when {
                c.contains("maximum efficiency") || c.contains("max efficiency") ||
                    c.contains("low-resource") || c.contains("low resource") ||
                    c.contains("minimal overhead") || c.contains("save battery") -> ZeroXOperatingMode.MAXIMUM_EFFICIENCY
                c.contains("maximum stability") || c.contains("max stability") ||
                    c.contains("stable performance") || c.contains("prioritize stability") ||
                    c.contains("steadier frame") || c.contains("smoothness focus") -> ZeroXOperatingMode.MAXIMUM_STABILITY
                c.contains("balanced") -> ZeroXOperatingMode.BALANCED_PERFORMANCE
                c.contains("smart adaptive") || c.contains("adaptive mode") || c.contains("best compatible") -> ZeroXOperatingMode.SMART_ADAPTIVE
                else -> null
            }
            if (clauseMode != null) {
                detectedMode = clauseMode
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.SET_OPERATING_MODE,
                        rawStatement = clause,
                        operatingMode = clauseMode
                    )
                )
            }

            // 3. Prepare / Game Booster orchestration
            if (c.contains("prepare") || c.contains("ready for") || c.contains("play ") ||
                c.contains("quick boost") || c.contains("cool down") || c.contains("cool phone") ||
                c.contains("gaming session") || c.contains("game booster") || c.contains("optimize for") ||
                c.contains("reduce lag") || c.contains("stop lag") || c.contains("fix lag") || c.contains("stutter") ||
                clauseGame != null && (c.contains("stability") || c.contains("low-resource") || c.contains("launch") || c.contains("open"))
            ) {
                sawBoosterGoal = true
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.WORK_WITH_GAME_BOOSTER,
                        rawStatement = clause,
                        targetGameQuery = clauseGame
                    )
                )
            }
            if (c.contains("start session") || c.contains("track session") ||
                (clauseGame != null && (c.startsWith("launch ") || c.contains("launch $clauseGame".lowercase(Locale.US))))
            ) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.START_SESSION,
                        rawStatement = clause,
                        targetGameQuery = clauseGame
                    )
                )
            }

            // 4. Device / Capabilities inspection
            if (c.contains("analyze") || c.contains("device iq") || c.contains("capabilit") ||
                c.contains("inspect my device") || c.contains("hardware") || c.contains("check my phone") ||
                c == "status" || c.contains("device status") || c.contains("check status") || c.contains("diagnostics")
            ) {
                sawAnalyze = true
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.ANALYZE_DEVICE,
                        rawStatement = clause,
                        targetGameQuery = clauseGame
                    )
                )
            }

            // 5. Thermal protection
            if (c.contains("thermal") || c.contains("overheat") || c.contains("overheating") ||
                c.contains("heat") || c.contains("hot") || c.contains("cool down") || c.contains("cool phone")
            ) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.ENABLE_THERMAL_GUARD,
                        rawStatement = clause,
                        boolArg = true
                    )
                )
            }

            // 6. Battery-aware policy
            if (c.contains("battery")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.ENABLE_BATTERY_GUARD,
                        rawStatement = clause,
                        boolArg = !c.contains("disable battery guard") && !c.contains("battery guard off")
                    )
                )
            }

            // 7. Low-End / Memory policy & Background workload reduction
            if (c.contains("low-end") || c.contains("low end") || c.contains("low ram") || c.contains("memory pressure")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.SET_LOW_END_MODE,
                        rawStatement = clause,
                        boolArg = true
                    )
                )
            }
            if (c.contains("background work") || c.contains("unnecessary work") || c.contains("polling") ||
                c.contains("overhead") || c.contains("reduce lag") || c.contains("stop lag") || c.contains("stutter")
            ) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.APPLY_POWER_EFFICIENCY,
                        rawStatement = clause,
                        boolArg = true
                    )
                )
            }

            // 8. FPS Intelligence
            if (c.contains("fps") || c.contains("frame rate") || c.contains("frame stability") || c.contains("stutter")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.INSPECT_FPS_INTELLIGENCE,
                        rawStatement = clause,
                        targetGameQuery = clauseGame
                    )
                )
            }

            // 9. Network diagnostics
            if (c.contains("network") || c.contains("ping") || c.contains("wifi") || c.contains("wi-fi") || c.contains("latency") || c.contains("jitter")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.RUN_NETWORK_DIAGNOSTICS,
                        rawStatement = clause
                    )
                )
            }

            // 10. Display / DND / Brightness / Rotation / Timeout
            if (c.contains("do not disturb") || c.contains("dnd") || c.contains("mute notifications") || c.contains("block notifications")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = clause,
                        boolArg = !c.contains("disable") && !c.contains("turn off"),
                        stringArg = "dnd"
                    )
                )
            }
            val pctMatch = Regex("""brightness\D{0,10}(\d{1,3})\s*%""").find(c)
            val rawBrightMatch = Regex("""brightness\D{0,10}(\d{1,3})\b""").find(c)
            val parsedBrightness: Int? = when {
                pctMatch != null -> {
                    val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100)
                    pct?.let { ((it / 100f) * 255f).toInt().coerceIn(1, 255) }
                }
                rawBrightMatch != null -> rawBrightMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 255)
                c.contains("max brightness") || c.contains("full brightness") -> 255
                c.contains("dim screen") || c.contains("low brightness") -> 75
                else -> null
            }
            if (parsedBrightness != null) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = clause,
                        intArg = parsedBrightness,
                        stringArg = "brightness"
                    )
                )
            }
            val timeoutMinMatch = Regex("""timeout\D{0,10}(\d{1,2})\s*(?:m|min|mins|minute|minutes)\b""").find(c)
            val timeoutSecMatch = Regex("""timeout\D{0,10}(\d{2,4})\s*(?:s|sec|secs|second|seconds)?\b""").find(c)
            val parsedTimeoutSec: Int? = when {
                timeoutMinMatch != null -> timeoutMinMatch.groupValues[1].toIntOrNull()?.times(60)?.coerceIn(30, 1800)
                timeoutSecMatch != null -> timeoutSecMatch.groupValues[1].toIntOrNull()?.coerceIn(15, 1800)
                else -> null
            }
            if (parsedTimeoutSec != null) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = clause,
                        intArg = parsedTimeoutSec,
                        stringArg = "timeout"
                    )
                )
            }
            if (c.contains("lock rotation") || c.contains("unlock rotation") ||
                c.contains("allow rotation") || c.contains("auto-rotate") ||
                c.contains("auto rotate") || c.contains("orientation lock")
            ) {
                val shouldLock = !c.contains("unlock") && !c.contains("allow rotation") &&
                    !(c.contains("auto-rotate on") || c.contains("auto rotate on") || c.contains("enable auto-rotate"))
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_DISPLAY,
                        rawStatement = clause,
                        boolArg = shouldLock,
                        stringArg = "rotate_lock"
                    )
                )
            }

            // 11. HUD vs No-HUD
            if (c.contains("no-hud") || c.contains("no hud") || c.contains("without hud") || c.contains("hide overlay")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_HUD,
                        rawStatement = clause,
                        boolArg = true
                    )
                )
            } else if (c.contains("show overlay") || c.contains("enable hud") || c.contains("floating overlay")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.CONFIGURE_HUD,
                        rawStatement = clause,
                        boolArg = false
                    )
                )
            }

            // 12. Restore / End Session / Cleanup / Reports / Save / Load
            if (c.contains("restore") || c.contains("revert") || c.contains("end session") || c.contains("stop session")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.RESTORE_AND_END_SESSION,
                        rawStatement = clause
                    )
                )
            }
            if (c.contains("clean up") || c.contains("cleanup") || c.contains("guide")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.SHOW_CLEANUP_GUIDE,
                        rawStatement = clause
                    )
                )
            }
            if (c.contains("report") || c.contains("history") || c.contains("benchmark")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.SHOW_REPORTS,
                        rawStatement = clause
                    )
                )
            }
            if (c.contains("save config") || c.contains("save configuration") || c.contains("save preset")) {
                operations.add(
                    StructuredCommandOperation(
                        intent = CommandIntentType.SAVE_CONFIGURATION,
                        rawStatement = clause,
                        stringArg = clauseGame ?: "Saved Preset"
                    )
                )
            }
            val loadCfgMatch = Regex("""(?:load|use|apply)\s+(?:config|configuration|preset)\s+(.+)""").find(clause.trim())
            if (loadCfgMatch != null) {
                val cfgName = loadCfgMatch.groupValues[1].trim().trim('"', '\'')
                if (cfgName.isNotBlank()) {
                    operations.add(
                        StructuredCommandOperation(
                            intent = CommandIntentType.LOAD_CONFIGURATION,
                            rawStatement = clause,
                            stringArg = cfgName
                        )
                    )
                }
            }
        }

        // If user asked for a compatible gaming configuration after analysis, promote to master booster plan
        if ((sawAnalyze || detectedMode != null) && rawInput.lowercase(Locale.US).contains("configuration") && !sawBoosterGoal) {
            operations.add(
                0,
                StructuredCommandOperation(
                    intent = CommandIntentType.WORK_WITH_GAME_BOOSTER,
                    rawStatement = rawInput,
                    targetGameQuery = globalGame
                )
            )
        }

        val deduped = operations.distinctBy {
            listOf(it.intent, it.targetGameQuery, it.operatingMode, it.boolArg, it.intArg, it.stringArg)
        }

        if (deduped.isEmpty()) {
            return ParsedCommandRequest(
                rawInput = rawInput,
                language = CommandInputLanguage.ENGLISH_NATURAL,
                operations = emptyList(),
                primaryIntent = CommandIntentType.UNSUPPORTED_OPERATION,
                ambiguities = listOf(
                    "Could not map '$rawInput' to a concrete ZeroX capability. Try naming a game, mode, device check, thermal guard, or cleanup action."
                ),
                clarificationOptions = listOf(
                    "Prepare my phone for Free Fire with maximum stability",
                    "Analyze my device, check thermal conditions, and recommend a mode",
                    "Switch to Maximum Efficiency and reduce unnecessary background work"
                )
            )
        }

        return buildRequestFromOperations(
            rawInput = rawInput,
            language = CommandInputLanguage.ENGLISH_NATURAL,
            operations = deduped,
            syntaxErrors = emptyList(),
            ambiguities = emptyList(),
            clarificationOptions = emptyList(),
            unsupportedReasons = unsupportedReasons
        )
    }

    private fun buildRequestFromOperations(
        rawInput: String,
        language: CommandInputLanguage,
        operations: List<StructuredCommandOperation>,
        syntaxErrors: List<String>,
        ambiguities: List<String>,
        clarificationOptions: List<String>,
        unsupportedReasons: List<String>
    ): ParsedCommandRequest {
        val targetGame = operations.firstNotNullOfOrNull { it.targetGameQuery }
        val mode = operations.lastOrNull { it.operatingMode != null }?.operatingMode
        val thermalGuard = operations.lastOrNull { it.intent == CommandIntentType.ENABLE_THERMAL_GUARD }?.boolArg
        val batteryGuard = operations.lastOrNull { it.intent == CommandIntentType.ENABLE_BATTERY_GUARD }?.boolArg
        val lowEnd = operations.lastOrNull { it.intent == CommandIntentType.SET_LOW_END_MODE }?.boolArg
        val noHud = operations.lastOrNull { it.intent == CommandIntentType.CONFIGURE_HUD }?.boolArg
        val dnd = operations.lastOrNull { it.intent == CommandIntentType.CONFIGURE_DISPLAY && it.stringArg == "dnd" }?.boolArg
        val timeout = operations.lastOrNull { it.intent == CommandIntentType.CONFIGURE_DISPLAY && it.stringArg == "timeout" }?.intArg
        val brightness = operations.lastOrNull { it.intent == CommandIntentType.CONFIGURE_DISPLAY && it.stringArg == "brightness" }?.intArg
        val rotateLock = operations.lastOrNull { it.intent == CommandIntentType.CONFIGURE_DISPLAY && it.stringArg == "rotate_lock" }?.boolArg
        val netCheck = operations.any { it.intent == CommandIntentType.RUN_NETWORK_DIAGNOSTICS }
        val reduceBg = operations.any { it.intent == CommandIntentType.APPLY_POWER_EFFICIENCY }
        val executeNow = operations.any { it.intent == CommandIntentType.EXECUTE_PLAN }

        val primary = when {
            operations.any { it.intent == CommandIntentType.WORK_WITH_GAME_BOOSTER } -> CommandIntentType.WORK_WITH_GAME_BOOSTER
            operations.any { it.intent == CommandIntentType.RESTORE_AND_END_SESSION } -> CommandIntentType.RESTORE_AND_END_SESSION
            operations.any { it.intent == CommandIntentType.ANALYZE_DEVICE } -> CommandIntentType.ANALYZE_DEVICE
            operations.any { it.intent == CommandIntentType.INSPECT_FPS_INTELLIGENCE } -> CommandIntentType.INSPECT_FPS_INTELLIGENCE
            operations.any { it.intent != CommandIntentType.EXECUTE_PLAN && it.intent != CommandIntentType.UNSUPPORTED_OPERATION } ->
                operations.first { it.intent != CommandIntentType.EXECUTE_PLAN && it.intent != CommandIntentType.UNSUPPORTED_OPERATION }.intent
            operations.isNotEmpty() -> operations.first().intent
            else -> CommandIntentType.UNSUPPORTED_OPERATION
        }

        return ParsedCommandRequest(
            rawInput = rawInput,
            language = language,
            operations = operations,
            primaryIntent = primary,
            targetGameQuery = targetGame,
            requestedMode = mode,
            requestedThermalGuard = thermalGuard,
            requestedBatteryGuard = batteryGuard,
            requestedLowEndMode = lowEnd,
            requestedNoHudMode = noHud,
            requestedDnd = dnd,
            requestedBrightness = brightness,
            requestedTimeoutSec = timeout,
            requestedAutoRotateLock = rotateLock,
            requestedNetworkCheck = netCheck,
            requestedReduceBackgroundWorkload = reduceBg,
            shouldExecuteImmediately = executeNow,
            syntaxErrors = syntaxErrors,
            ambiguities = ambiguities,
            clarificationOptions = clarificationOptions,
            unsupportedReasons = unsupportedReasons.distinct()
        )
    }

    fun resolveGameQuery(rawText: String, knownGames: List<GameProfile>): String? {
        val lower = rawText.lowercase(Locale.US)
        // 1. Exact/substring match against library profiles
        for (game in knownGames) {
            val gLower = game.name.lowercase(Locale.US)
            if (lower.contains(gLower)) return game.name
            val parts = gLower.split("/", ":").map { it.trim() }.filter { it.length >= 3 }
            if (parts.any { lower.contains(it) }) return game.name
        }
        // 2. Built-in aliases (bounded word boundaries for short aliases like "ff")
        for ((canonical, aliases) in builtInGameAliases) {
            for (alias in aliases) {
                val pattern = if (alias.length <= 3) Regex("""\b${Regex.escape(alias)}\b""") else null
                val matched = if (pattern != null) pattern.containsMatchIn(lower) else lower.contains(alias)
                if (matched) {
                    val libraryMatch = knownGames.firstOrNull {
                        it.name.equals(canonical, ignoreCase = true) ||
                            it.name.contains(canonical.substringBefore(" "), ignoreCase = true)
                    }
                    return libraryMatch?.name ?: canonical
                }
            }
        }
        return null
    }

    fun parseOperatingModeToken(raw: String?): ZeroXOperatingMode? {
        val norm = raw?.trim()?.uppercase(Locale.US)?.replace('-', '_')?.replace(' ', '_') ?: return null
        return when (norm) {
            "MAXIMUM_EFFICIENCY", "MAX_EFFICIENCY", "EFFICIENCY", "BATTERY", "LOW_RESOURCE" ->
                ZeroXOperatingMode.MAXIMUM_EFFICIENCY
            "BALANCED", "BALANCED_PERFORMANCE" ->
                ZeroXOperatingMode.BALANCED_PERFORMANCE
            "MAXIMUM_STABILITY", "MAX_STABILITY", "STABILITY", "SMOOTHNESS", "SMOOTHNESS_FOCUS" ->
                ZeroXOperatingMode.MAXIMUM_STABILITY
            "SMART_ADAPTIVE", "ADAPTIVE", "AUTO", "SMART" ->
                ZeroXOperatingMode.SMART_ADAPTIVE
            else -> null
        }
    }
}
