package com.au12.bitting.core

object Repo {
    private val part = Regex("^[A-Za-z0-9_.-]+$")

    /**
     * Turns what someone typed or pasted into owner/name: accepts `owner/name`, a github.com address (with or
     * without `.git`, `www.` or a trailing path) or `git@github.com:owner/name.git`. Null when it isn't a repo.
     */
    fun normalize(input: String): String? {
        var s = input.trim()
        for (prefix in listOf("git@github.com:", "ssh://git@github.com/", "https://", "http://")) {
            if (s.startsWith(prefix, ignoreCase = true)) s = s.substring(prefix.length)
        }
        for (host in listOf("www.github.com/", "github.com/")) {
            if (s.startsWith(host, ignoreCase = true)) s = s.substring(host.length)
        }
        val pieces = s.split('/').filter { it.isNotEmpty() }
        if (pieces.size < 2) return null
        val owner = pieces[0]
        var name = pieces[1]
        if (name.endsWith(".git", ignoreCase = true)) name = name.dropLast(4)
        if (!part.matches(owner) || !part.matches(name)) return null
        if (owner == "." || owner == ".." || name == "." || name == "..") return null
        return "$owner/$name"
    }

    fun owner(repo: String): String = repo.substringBefore('/')

    /** The part after the slash, for default file names and aliases: "au12/Siphon" → "Siphon". */
    fun shortName(repo: String): String = repo.substringAfterLast('/')

    /** What GitHub accepts as a new repo's name: letters, digits, `-`, `_` and `.`, at most 100 characters. */
    fun isValidNewName(name: String): Boolean =
        name.length in 1..100 && part.matches(name) && name != "." && name != ".." && !name.endsWith(".git", ignoreCase = true)
}

object Password {
    private val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray()

    /**
     * Letters and digits only (no look-alikes), so it survives Gradle properties, YAML and shells untouched.
     * 28 characters from 57 is about 163 bits. Same alphabet as the Mac app.
     */
    fun generate(length: Int = 28, random: java.security.SecureRandom = java.security.SecureRandom()): String =
        String(CharArray(length) { alphabet[random.nextInt(alphabet.size)] })
}
