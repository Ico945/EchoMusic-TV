package com.kutv.music.update

/**
 * Compares SemVer-like release tags such as `v0.5.0-native.10`, `0.5.0-native.11-debug`,
 * and `0.5.0` so in-app update checks handle multi-digit pre-release counters accurately.
 */
object AppVersionComparator {
    fun normalize(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('+')
            .trim()
        return if (trimmed.endsWith("-debug", ignoreCase = true)) {
            trimmed.dropLast("-debug".length)
        } else {
            trimmed
        }
    }

    fun compare(left: String, right: String): Int {
        val parsedLeft = parse(left)
        val parsedRight = parse(right)
        for (index in 0 until 3) {
            val diff = parsedLeft.core[index].compareTo(parsedRight.core[index])
            if (diff != 0) return diff
        }
        return comparePreRelease(parsedLeft.preRelease, parsedRight.preRelease)
    }

    fun isNewer(remoteVersion: String, currentVersion: String): Boolean =
        compare(remoteVersion, currentVersion) > 0

    private data class ParsedVersion(
        val core: List<Int>,
        val preRelease: List<String>,
    )

    private fun parse(raw: String): ParsedVersion {
        val clean = normalize(raw)
        val dashIndex = clean.indexOf('-')
        val corePart = if (dashIndex >= 0) clean.substring(0, dashIndex) else clean
        val prePart = if (dashIndex >= 0) clean.substring(dashIndex + 1) else ""
        val coreNumbers = corePart.split('.').map { it.toIntOrNull() ?: 0 }
        val paddedCore = List(3) { idx -> coreNumbers.getOrElse(idx) { 0 } }
        val preTokens = if (prePart.isBlank()) {
            emptyList()
        } else {
            prePart.split('.', '-').filter(String::isNotBlank)
        }
        return ParsedVersion(paddedCore, preTokens)
    }

    private fun comparePreRelease(left: List<String>, right: List<String>): Int {
        if (left.isEmpty() && right.isEmpty()) return 0
        // Stable version without pre-release tag outranks a pre-release of the same core version.
        if (left.isEmpty()) return 1
        if (right.isEmpty()) return -1
        val limit = maxOf(left.size, right.size)
        for (i in 0 until limit) {
            if (i >= left.size) return -1
            if (i >= right.size) return 1
            val a = left[i]
            val b = right[i]
            val numA = a.toLongOrNull()
            val numB = b.toLongOrNull()
            val diff = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1
                numB != null -> 1
                else -> a.compareTo(b, ignoreCase = true)
            }
            if (diff != 0) return diff
        }
        return 0
    }
}
