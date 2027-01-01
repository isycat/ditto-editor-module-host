package com.isycat.ditto.github.ui

import com.isycat.ditto.github.GitCommit

/** One directed curve segment between lanes in the commit graph. */
internal data class GraphEdge(val fromLane: Int, val toLane: Int, val colorIndex: Int)

/** Topological lane layout for one commit row in the history. */
internal data class GraphRow(
    val commit: GitCommit,
    val lane: Int,
    val colorIndex: Int,
    val activeLanes: List<Int>,
    val incomingEdges: List<GraphEdge>,
    val outgoingEdges: List<GraphEdge>,
    val laneCount: Int,
)

/**
 * Computes a deterministic topological lane layout for [commits] (newest first) for rendering a compact commit graph.
 */
internal fun computeGraphLanes(commits: List<GitCommit>): List<GraphRow> {
    val state = LaneState()
    return commits.map { state.place(it) }
}

private class LaneState {
    private val lanes = mutableListOf<String?>()
    private val laneColors = mutableListOf<Int>()
    private var nextColor = 0

    fun place(commit: GitCommit): GraphRow {
        val matching = lanes.indices.filter { lanes[it] == commit.hash }
        val commitLane = matching.firstOrNull() ?: allocate(commit.hash)
        val commitColor = laneColors[commitLane]
        val incoming = collectIncoming(commit.hash, commitLane).filter { matching.isNotEmpty() || it.toLane != commitLane }
        matching.drop(1).forEach { lanes[it] = null }
        val outgoing = routeParents(commit, commitLane, commitColor)
        trimTrailingNulls()
        val active = lanes.indices.filter { lanes[it] != null }
        val maxLane = listOfNotNull(
            commitLane,
            incoming.maxOfOrNull { maxOf(it.fromLane, it.toLane) },
            outgoing.maxOfOrNull { maxOf(it.fromLane, it.toLane) },
        ).maxOrNull() ?: 0
        return GraphRow(commit, commitLane, commitColor, active, incoming, outgoing, maxLane + 1)
    }

    private fun collectIncoming(hash: String, commitLane: Int): List<GraphEdge> = buildList {
        for (i in lanes.indices) {
            val expected = lanes[i] ?: continue
            add(GraphEdge(i, if (expected == hash) commitLane else i, laneColors[i]))
        }
    }

    private fun routeParents(commit: GitCommit, commitLane: Int, commitColor: Int): List<GraphEdge> = buildList {
        if (commit.parents.isEmpty()) {
            addPassThrough(commitLane, skipped = null)
            lanes[commitLane] = null
            return@buildList
        }
        val mergedFrom = routeFirstParent(commit.parents.first(), commitLane, commitColor)
        addPassThrough(commitLane, skipped = mergedFrom)
        for (parent in commit.parents.drop(1)) {
            val target = lanes.indices.firstOrNull { lanes[it] == parent } ?: allocate(parent)
            add(GraphEdge(commitLane, target, laneColors[target]))
        }
    }

    private fun MutableList<GraphEdge>.routeFirstParent(firstParent: String, commitLane: Int, commitColor: Int): Int? {
        val existing = lanes.indices.firstOrNull { it != commitLane && lanes[it] == firstParent }
        return when {
            existing == null -> {
                lanes[commitLane] = firstParent
                add(GraphEdge(commitLane, commitLane, commitColor))
                null
            }
            existing < commitLane -> {
                lanes[commitLane] = null
                add(GraphEdge(commitLane, existing, commitColor))
                null
            }
            else -> {
                val mergedColor = laneColors[existing]
                lanes[commitLane] = firstParent
                lanes[existing] = null
                add(GraphEdge(commitLane, commitLane, commitColor))
                add(GraphEdge(existing, commitLane, mergedColor))
                existing
            }
        }
    }

    private fun MutableList<GraphEdge>.addPassThrough(commitLane: Int, skipped: Int?) {
        for (i in lanes.indices) {
            if (i != commitLane && i != skipped && lanes[i] != null) add(GraphEdge(i, i, laneColors[i]))
        }
    }

    private fun allocate(hash: String): Int {
        val color = nextColor++
        val free = lanes.indexOfFirst { it == null }
        return if (free >= 0) {
            lanes[free] = hash
            laneColors[free] = color
            free
        } else {
            lanes += hash
            laneColors += color
            lanes.lastIndex
        }
    }

    private fun trimTrailingNulls() {
        while (lanes.isNotEmpty() && lanes.last() == null) {
            lanes.removeAt(lanes.lastIndex)
            laneColors.removeAt(laneColors.lastIndex)
        }
    }
}
