package com.xnotes.custom.sync.merge

/**
 * Three-way page-list merger against a common baseline using LCS alignment.
 *
 * Non-overlapping page edits on two devices merge automatically. Same-page clashes keep the
 * local run and report clashed result indices so the caller also preserves a conflict copy.
 */
object PageMerge {
    /** One page in the merged result: which side supplies it and its 0-based index there. */
    data class Ref(val local: Boolean, val index: Int)

    /** [clashed] holds 0-based result indices where both sides modified the same base page. */
    class Result(val pages: List<Ref>, val clashed: List<Int>)

    /** Above this many DP cells per alignment, merge is skipped in favor of a conflict copy. */
    private const val MAX_CELLS = 4_000_000L

    fun fits(base: List<String>, local: List<String>, remote: List<String>): Boolean =
        base.size.toLong() * local.size <= MAX_CELLS && base.size.toLong() * remote.size <= MAX_CELLS

    fun merge(
        base: List<String>,
        local: List<String>,
        remote: List<String>,
        preferRemote: Boolean = false,
    ): Result? {
        val toLocal = align(base, local) ?: return null
        val toRemote = align(base, remote) ?: return null
        val out = ArrayList<Ref>()
        val clashed = ArrayList<Int>()
        var b = 0
        var l = 0
        var r = 0

        val localToBase = IntArray(local.size) { -1 }.also { m ->
            toLocal.forEachIndexed { bi, li -> if (li >= 0) m[li] = bi }
        }
        val remoteToBase = IntArray(remote.size) { -1 }.also { m ->
            toRemote.forEachIndexed { bi, ri -> if (ri >= 0) m[ri] = bi }
        }

        // Reject if one side moved a base page that the other side modified or removed.
        val baseSet = base.toHashSet()
        fun movedAgainstChange(side: List<String>, toBase: IntArray, other: List<String>): Boolean {
            val otherSet = other.toHashSet()
            return side.indices.any { toBase[it] < 0 && side[it] in baseSet && side[it] !in otherSet }
        }
        if (movedAgainstChange(local, localToBase, remote) || movedAgainstChange(remote, remoteToBase, local)) {
            return null
        }

        class NewPage(val after: Int, val before: Int, val ref: Ref)

        fun newPages(from: Int, to: Int, toBase: IntArray, isLocal: Boolean, bEnd: Int): List<NewPage> {
            val list = ArrayList<NewPage>()
            for (i in from until to) {
                if (toBase[i] >= 0) continue
                val after = (i - 1 downTo from).firstOrNull { toBase[it] >= 0 }?.let { toBase[it] } ?: -1
                val before = (i + 1 until to).firstOrNull { toBase[it] >= 0 }?.let { toBase[it] } ?: bEnd
                list.add(NewPage(after, before, Ref(isLocal, i)))
            }
            return list
        }

        fun chunk(bEnd: Int, lEnd: Int, rEnd: Int) {
            val bc = base.subList(b, bEnd)
            val lc = local.subList(l, lEnd)
            val rc = remote.subList(r, rEnd)
            when {
                lc == bc -> (r until rEnd).forEach { out.add(Ref(false, it)) }
                rc == bc || lc == rc -> (l until lEnd).forEach { out.add(Ref(true, it)) }
                else -> {
                    val fromLocal = newPages(l, lEnd, localToBase, true, bEnd)
                    val fromRemote = newPages(r, rEnd, remoteToBase, false, bEnd)
                    val sameBaseChanged = (b until bEnd).any { toLocal[it] < 0 && toRemote[it] < 0 }
                    if (sameBaseChanged && fromLocal.isNotEmpty() && fromRemote.isNotEmpty()) {
                        val sameShapeLocal = lEnd - l == bEnd - b
                        val sameShapeRemote = rEnd - r == bEnd - b
                        if (sameShapeLocal && sameShapeRemote) {
                            for (i in 0 until (bEnd - b)) {
                                val bi = b + i
                                val li = l + i
                                val ri = r + i
                                val localEdited = local[li] != base[bi]
                                val remoteEdited = remote[ri] != base[bi]
                                when {
                                    localEdited && !remoteEdited -> out.add(Ref(true, li))
                                    !localEdited && remoteEdited -> out.add(Ref(false, ri))
                                    !localEdited && !remoteEdited -> out.add(Ref(true, li))
                                    local[li] == remote[ri] -> out.add(Ref(true, li))
                                    else -> {
                                        out.add(if (preferRemote) Ref(false, ri) else Ref(true, li))
                                        clashed.add(out.size - 1)
                                    }
                                }
                            }
                        } else if (preferRemote) {
                            for ((i, ri) in (r until rEnd).withIndex()) {
                                out.add(Ref(false, ri))
                                if (!sameShapeRemote || toLocal[b + i] < 0) clashed.add(out.size - 1)
                            }
                        } else {
                            for ((i, li) in (l until lEnd).withIndex()) {
                                out.add(Ref(true, li))
                                if (!sameShapeLocal || toRemote[b + i] < 0) clashed.add(out.size - 1)
                            }
                        }
                    } else {
                        (fromLocal + fromRemote)
                            .sortedWith(
                                compareBy(
                                    { it.after },
                                    { it.before },
                                    { if (preferRemote) it.ref.local else !it.ref.local },
                                ),
                            )
                            .forEach { out.add(it.ref) }
                    }
                }
            }
        }

        while (true) {
            var k = b
            while (k < base.size && (toLocal[k] < 0 || toRemote[k] < 0)) k++
            if (k == base.size) {
                chunk(base.size, local.size, remote.size)
                break
            }
            chunk(k, toLocal[k], toRemote[k])
            out.add(Ref(true, toLocal[k]))
            b = k + 1
            l = toLocal[k] + 1
            r = toRemote[k] + 1
        }
        return Result(out, clashed)
    }

    /** Longest common subsequence alignment mapping each index of [a] to [b], or -1. */
    private fun align(a: List<String>, b: List<String>): IntArray? {
        if (a.size.toLong() * b.size > MAX_CELLS) return null
        val n = a.size
        val m = b.size
        val len = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                len[i][j] = if (a[i] == b[j]) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
            }
        }
        val match = IntArray(n) { -1 }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> {
                    match[i] = j
                    i++
                    j++
                }
                len[i + 1][j] >= len[i][j + 1] -> i++
                else -> j++
            }
        }
        return match
    }
}
