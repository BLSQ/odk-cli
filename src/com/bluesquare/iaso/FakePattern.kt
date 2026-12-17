package com.bluesquare.iaso

import kotlin.random.Random

/**
 * A text that a constraint's `regex(., '...')` accept (see `fake` in the README). The plausible text is reshaped first,
 * so a name stays a name: as is, capitalized, without accents, in capitals (`^([A-Z]{1,70}\s?)+$`: `JOSEPH MOREAU`),
 * letters and digits only (`^[A-Z0-9]+$`: `KN-4827` gives `KN4827`), letters only, digits only (`^[0-9]+$`: `4827`).
 * Else one is made from the pattern itself (`^[0-9]{9}$`, `^(\+?237)?[26][0-9]{8}$`, `^[0-9]{7}-[A-Z]{3}-[0-9]{4}$`):
 * the forms use a handful of them, with variations. Else the plausible text, that the form then refuses.
 */
internal class FakePattern(private val random: Random) {

    fun fit(plausible: String, patterns: List<Regex>): String {
        if (patterns.isEmpty()) return plausible
        fun matches(text: String) = patterns.all { it.containsMatchIn(text) }
        return shapes(plausible).firstOrNull(::matches)
            ?: patterns.firstNotNullOfOrNull { generator(it.pattern)?.let(::make) }?.takeIf(::matches)
            ?: plausible
    }

    private fun shapes(text: String): List<String> {
        val plain = withoutAccents(text)
        return listOf(
            text,
            text.replaceFirstChar { it.uppercaseChar() },
            plain,
            plain.replaceFirstChar { it.uppercaseChar() },
            text.uppercase(),
            plain.uppercase(),
            plain.replace(NOT_LETTER_OR_DIGIT, ""),
            plain.uppercase().replace(NOT_LETTER_OR_SPACE, ""),
            plain.replace(NOT_LETTER, ""),
            text.replace(NOT_DIGIT, ""),
        )
    }

    private fun make(node: Node): String = StringBuilder().also { node.emit(random, it) }.toString()

    /** A part of a pattern, that writes a text it matches. */
    internal sealed interface Node {
        fun emit(random: Random, out: StringBuilder)
    }

    private class OneOf(private val pool: List<Char>) : Node {
        override fun emit(random: Random, out: StringBuilder) {
            out.append(pool.random(random))
        }
    }

    private class Sequence(private val nodes: List<Node>) : Node {
        override fun emit(random: Random, out: StringBuilder) = nodes.forEach { it.emit(random, out) }
    }

    private class Either(private val options: List<Node>) : Node {
        override fun emit(random: Random, out: StringBuilder) = options.random(random).emit(random, out)
    }

    private class Times(private val node: Node, private val min: Int, private val max: Int) : Node {
        override fun emit(random: Random, out: StringBuilder) = repeat(random.nextInt(min, max + 1)) { node.emit(random, out) }
    }

    /**
     * Reads a pattern: literals, `.`, classes (`[A-Z0-9' -]`, `[^@\s]`, ranges, `\d`/`\s`/`\w` and their negations),
     * groups with `|`, quantifiers (`?`, `*`, `+`, `{n}`, `{n,}`, `{n,m}`); anchors write nothing. Null for what it
     * does not read (look-arounds, back-references).
     */
    private class Reader(private val pattern: String) {
        private var at = 0

        fun all(): Node? = either().takeIf { at == pattern.length }

        private fun either(): Node? {
            val options = mutableListOf(sequence() ?: return null)
            while (peek() == '|') {
                at++
                options += sequence() ?: return null
            }
            return options.singleOrNull() ?: Either(options)
        }

        private fun sequence(): Node? {
            val nodes = mutableListOf<Node>()
            while (at < pattern.length && peek() != '|' && peek() != ')') {
                nodes += quantified(atom() ?: return null)
            }
            return Sequence(nodes)
        }

        private fun atom(): Node? = when (val c = pattern[at++]) {
            '(' -> group()
            '[' -> charClass()
            '\\' -> pattern.getOrNull(at++)?.let(::escape)?.let(::OneOf)
            '.' -> OneOf(LETTERS)
            '^', '$' -> Sequence(emptyList())
            else -> OneOf(listOf(c))
        }

        private fun group(): Node? {
            if (pattern.startsWith("?:", at)) at += 2 else if (peek() == '?') return null
            val inner = either()
            return if (peek() == ')') inner.also { at++ } else null
        }

        private fun charClass(): Node? {
            val negated = peek() == '^'
            if (negated) at++
            val chars = mutableSetOf<Char>()
            while (peek() != ']') {
                chars += classItem() ?: return null
            }
            at++
            val pool = if (negated) PRINTABLE.filter { it !in chars } else chars.toList()
            return pool.takeIf { it.isNotEmpty() }?.let(::OneOf)
        }

        private fun classItem(): List<Char>? {
            val c = pattern.getOrNull(at++) ?: return null
            if (c == '\\') return escape(pattern.getOrNull(at++) ?: return null)
            if (peek() == '-' && pattern.getOrNull(at + 1).let { it != null && it != ']' }) {
                val end = pattern[at + 1]
                at += 2
                return (c..end).toList()
            }
            return listOf(c)
        }

        private fun quantified(node: Node): Node {
            val (min, max) = when (peek()) {
                '?' -> 0 to 1
                '*' -> 0 to MORE
                '+' -> 1 to 1 + MORE
                '{' -> braces() ?: return node
                else -> return node
            }
            at++
            if (peek() == '?' || peek() == '+') at++
            return Times(node, min, minOf(max, min + MORE))
        }

        /** `{n}`, `{n,}`, `{n,m}`, read up to its `}` (left on it). */
        private fun braces(): Pair<Int, Int>? {
            val end = pattern.indexOf('}', at).takeIf { it > 0 } ?: return null
            val bounds = pattern.substring(at + 1, end).split(",")
            val min = bounds[0].trim().toIntOrNull() ?: return null
            val max = if (bounds.size == 1) min else bounds[1].trim().toIntOrNull() ?: (min + MORE)
            at = end
            return min to max
        }

        private fun peek(): Char? = pattern.getOrNull(at)
    }

    companion object {
        /** At most this many more repetitions than the minimum: `[A-Z]{1,70}` gives 1 to 9 letters. */
        private const val MORE = 8
        private val DIGITS = ('0'..'9').toList()
        private val LETTERS = ('a'..'z').toList()
        private val PRINTABLE = ('A'..'Z') + LETTERS + DIGITS
        private val NOT_LETTER = Regex("[^A-Za-z]")
        private val NOT_DIGIT = Regex("[^0-9]")
        private val NOT_LETTER_OR_DIGIT = Regex("[^A-Za-z0-9]")
        private val NOT_LETTER_OR_SPACE = Regex("[^A-Z ]")

        private fun escape(c: Char): List<Char>? = when (c) {
            'd' -> DIGITS
            'D', 'S' -> LETTERS
            's' -> listOf(' ')
            'w' -> PRINTABLE
            'W' -> listOf(' ')
            'b', 'B', in '1'..'9' -> null
            else -> listOf(c)
        }

        internal fun generator(pattern: String): Node? = try {
            Reader(pattern).all()
        } catch (e: IndexOutOfBoundsException) {
            null
        }

        private fun withoutAccents(text: String) =
            java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    }
}
