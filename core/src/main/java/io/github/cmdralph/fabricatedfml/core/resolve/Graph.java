package io.github.cmdralph.fabricatedfml.core.resolve;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/** A directed graph over the numbers below its size. Nothing here recurses: mods may form chains of any length. */
final class Graph {
	private final List<List<Integer>> successors;

	Graph(int size) {
		successors = new ArrayList<>(size);
		for (int i = 0; i < size; i++) successors.add(new ArrayList<>());
	}

	void add(int from, int to) {
		successors.get(from).add(to);
	}

	/** Adds the edges that close no circle together with the ones already here, which must have none. */
	void addWithoutCircles(List<int[]> edges) {
		Graph all = new Graph(successors.size());
		for (int from = 0; from < successors.size(); from++) all.successors.get(from).addAll(successors.get(from));
		for (int[] edge : edges) all.add(edge[0], edge[1]);
		int[] component = all.components();
		for (int[] edge : edges) {
			if (component[edge[0]] != component[edge[1]]) add(edge[0], edge[1]);
		}
	}

	/** Tarjan's strongly connected components: nodes that reach each other have the same number. */
	int[] components() {
		int size = successors.size();
		int[] component = new int[size];
		int[] visited = new int[size];
		int[] low = new int[size];
		int[] next = new int[size];
		boolean[] open = new boolean[size];
		int[] stack = new int[size];
		int[] path = new int[size];
		int stacked = 0;
		int count = 0;
		int components = 0;
		for (int root = 0; root < size; root++) {
			if (visited[root] != 0) continue;
			int depth = 0;
			path[0] = root;
			while (depth >= 0) {
				int node = path[depth];
				if (visited[node] == 0) {
					visited[node] = low[node] = ++count;
					stack[stacked++] = node;
					open[node] = true;
				}
				if (next[node] < successors.get(node).size()) {
					int child = successors.get(node).get(next[node]++);
					if (visited[child] == 0) path[++depth] = child;
					else if (open[child]) low[node] = Math.min(low[node], visited[child]);
					continue;
				}
				depth--;
				if (depth >= 0) low[path[depth]] = Math.min(low[path[depth]], low[node]);
				if (low[node] != visited[node]) continue;
				int member;
				do {
					member = stack[--stacked];
					open[member] = false;
					component[member] = components;
				} while (member != node);
				components++;
			}
		}
		return component;
	}

	/** Every node after its predecessors, the lowest first among those that are free. The graph must have no circle. */
	List<Integer> order() {
		int[] waiting = new int[successors.size()];
		successors.forEach(list -> list.forEach(to -> waiting[to]++));
		PriorityQueue<Integer> free = new PriorityQueue<>();
		for (int i = 0; i < waiting.length; i++) {
			if (waiting[i] == 0) free.add(i);
		}
		List<Integer> order = new ArrayList<>(waiting.length);
		while (!free.isEmpty()) {
			int node = free.remove();
			order.add(node);
			for (int to : successors.get(node)) {
				if (--waiting[to] == 0) free.add(to);
			}
		}
		return order;
	}
}
