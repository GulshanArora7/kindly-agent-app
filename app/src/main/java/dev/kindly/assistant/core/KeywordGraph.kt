package dev.kindly.assistant.core

/**
 * The phrases a wake-word model is listening for, as sequences of the model's word pieces, laid
 * out so that a stream of pieces can be followed one at a time and a finished phrase noticed the
 * moment its last piece arrives (an Aho-Corasick trie).
 */
class KeywordGraph(phrases: List<Pair<String, List<Int>>>, private val boost: Float) {
    class Node internal constructor(val token: Int, val level: Int, internal val score: Float) {
        internal val next = HashMap<Int, Node>()
        internal var fail: Node? = null
        internal var output: Node? = null
        var phrase: String? = null
            internal set
        val isRoot: Boolean get() = token == -1
    }

    val root = Node(-1, 0, 0f)

    init {
        for ((phrase, pieces) in phrases) {
            if (pieces.isEmpty()) continue
            var node = root
            for (piece in pieces) node = node.next.getOrPut(piece) { Node(piece, node.level + 1, node.score + boost) }
            node.phrase = phrase
        }
        root.fail = root
        val queue = ArrayDeque<Node>()
        for (child in root.next.values) {
            child.fail = root
            queue += child
        }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            for ((piece, child) in node.next) {
                var fail = node.fail!!
                while (!fail.isRoot && piece !in fail.next) fail = fail.fail!!
                child.fail = fail.next[piece]?.takeIf { it !== child } ?: root
                val reached = child.fail!!
                child.output = if (reached.phrase != null) reached else reached.output
                queue += child
            }
        }
    }

    /** Follows one piece from [state]. Returns the change in score and the new state. */
    fun step(state: Node, piece: Int): Pair<Float, Node> {
        state.next[piece]?.let { return boost to it }
        var node = state.fail!!
        while (!node.isRoot && piece !in node.next) node = node.fail!!
        node = node.next[piece] ?: node
        return (node.score - state.score) to node
    }

    /** The phrase that ends at [state], if one does. */
    fun matched(state: Node): Node? = if (state.phrase != null) state else state.output

    companion object {
        /**
         * Splits a phrase into the model's word pieces by taking the longest known piece each time.
         * Returns null when part of it cannot be spelled with the pieces the model knows.
         */
        fun pieces(phrase: String, vocabulary: Map<String, Int>): List<Int>? {
            val out = ArrayList<Int>()
            for (word in phrase.uppercase().split(" ").filter { it.isNotBlank() }) {
                val text = "▁$word"
                var at = 0
                while (at < text.length) {
                    var length = text.length - at
                    while (length > 0 && text.substring(at, at + length) !in vocabulary) length--
                    if (length == 0) return null
                    out += vocabulary.getValue(text.substring(at, at + length))
                    at += length
                }
            }
            return out
        }
    }
}
