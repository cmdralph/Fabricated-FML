package io.github.cmdralph.fabricatedfml.core.enums;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.objectweb.asm.tree.ClassNode;

import io.github.cmdralph.fabricatedfml.core.json.JsonException;

/** What the runtime does with an {@link EnumPlan} as the game's classes load. */
public final class EnumAdditions {
	private final Map<String, EnumPlan.Target> plan;
	private final EnumTable table;

	/**
	 * @param plan  the text of the plan of this launch
	 * @param table the text of the {@link EnumTable}
	 */
	public EnumAdditions(String plan, String table) throws JsonException {
		this.plan = EnumPlan.read(plan);
		this.table = EnumTable.parse(table);
	}

	/**
	 * The mixins that name the enums to change.
	 *
	 * @param isThere whether the class path has a file: the client's enums aren't there on a server
	 */
	public List<String> mixins(Predicate<String> isThere) {
		return plan.entrySet().stream().filter(target -> isThere.test(target.getKey() + ".class")).map(target -> target.getValue().mixin()).toList();
	}

	/** Adds the constants to a class that the plan names. */
	public void extend(ClassNode node) {
		EnumPlan.Target target = plan.get(node.name);
		if (target == null) return;
		EnumInfo about = table.enums().get(node.name);
		if (about == null) about = EnumInfo.of(node, table.api());
		EnumExtender.extend(node, target.entries(), about, table.api());
	}

	/** Makes a class that the plan names answer what was added to it. */
	public void answer(ClassNode node) {
		if (plan.containsKey(node.name)) EnumExtender.answer(node, table.api());
	}
}
