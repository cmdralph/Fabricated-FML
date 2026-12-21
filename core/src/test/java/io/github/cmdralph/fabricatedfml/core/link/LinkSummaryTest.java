package io.github.cmdralph.fabricatedfml.core.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.core.json.Json;

class LinkSummaryTest {
	private static LinkProblem missing(String in, String owner, String member) {
		return new LinkProblem(member == null ? LinkProblem.Kind.MISSING_CLASS : LinkProblem.Kind.MISSING_METHOD, in, owner, member);
	}

	private static List<LinkProblem> problems() {
		List<LinkProblem> problems = new ArrayList<>();
		for (int i = 6; i >= 0; i--) problems.add(missing("mod/C" + i + ".a()V", "game/world/Level", "tick()V"));
		problems.add(missing("mod/C0.b()V", "game/world/Level", "tick()V"));
		problems.add(missing("mod/C0.a()V", "game/world/Level", "tick()V"));
		problems.add(missing("mod/C1", "game/gui/Screen", null));
		problems.add(missing("mod/C1", "game/Alpha", null));
		return problems;
	}

	@Test
	void groupsByWhatIsReferredToMostReferencedFirst() {
		LinkSummary summary = new LinkSummary();
		summary.add(problems());

		assertEquals("""
				{"total":10,"kinds":{"MISSING_CLASS":2,"MISSING_METHOD":8},"groups":[\
				{"kind":"MISSING_METHOD","owner":"game/world/Level","member":"tick()V","classes":7,\
				"examples":["mod/C0","mod/C1","mod/C2","mod/C3","mod/C4"]},\
				{"kind":"MISSING_CLASS","owner":"game/Alpha","member":null,"classes":1,"examples":["mod/C1"]},\
				{"kind":"MISSING_CLASS","owner":"game/gui/Screen","member":null,"classes":1,"examples":["mod/C1"]}],\
				"packages":{"game/world":8,"game":1,"game/gui":1}}""", Json.write(summary.toJson(), false));
	}

	@Test
	void doesNotDependOnTheOrderProblemsArriveIn() {
		LinkSummary forward = new LinkSummary();
		forward.add(problems());
		LinkSummary backward = new LinkSummary();
		List<LinkProblem> reversed = new ArrayList<>(problems());
		Collections.reverse(reversed);
		for (LinkProblem problem : reversed) backward.add(List.of(problem));

		assertEquals(Json.write(forward.toJson(), false), Json.write(backward.toJson(), false));
		assertEquals(forward.toMarkdown(10), backward.toMarkdown(10));
	}

	@Test
	void writesTablesOfTheTopEntriesThatNamesCannotBreak() {
		LinkSummary summary = new LinkSummary();
		summary.add(problems());
		summary.add(List.of(missing("mod/C1", "bad|`\nname", null), missing("mod/C2", "bad|`\nname", null)));

		String markdown = summary.toMarkdown(2);

		assertTrue(markdown.contains("| MISSING_METHOD | `game/world/Level.tick()V` | 7 | `mod/C0` |"), markdown);
		assertTrue(markdown.contains("| MISSING_CLASS | `bad\\|'?name` | 2 | `mod/C1` |"), markdown);
		assertTrue(!markdown.contains("game/Alpha"), markdown);
		assertEquals(Map.of(), new LinkSummary().toJson().get("kinds"));
	}
}
