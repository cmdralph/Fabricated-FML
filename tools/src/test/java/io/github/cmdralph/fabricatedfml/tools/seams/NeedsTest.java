package io.github.cmdralph.fabricatedfml.tools.seams;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import io.github.cmdralph.fabricatedfml.tools.PatchedClasses;

/** What {@code needs.json} says each hook relies on, for each rule of it. */
class NeedsTest {
	private static final String WORLD = "net/minecraft/World";
	private static final String CONSTRUCTOR = "<init>()V";
	private static final String OTHER_CONSTRUCTOR = "<init>(I)V";
	private static final String DELEGATING = "<init>(J)V";
	private static final String ADDED_CONSTRUCTOR = "<init>(Ljava/lang/String;)V";
	private static final String OF_ANOTHER_TYPE = "<init>(Ljava/lang/Number;)V";

	/** A line starting with {@code +} is one the platform adds, one starting with {@code -} one it removes. */
	private static final String SOURCE = """
			package net.minecraft;
			public class World {
			+	public java.util.ArrayDeque<String> stack;
			+	public String twice;
			+	public String viaAdded;
			+	public String outside;
			+	public String lazy;
			+	public int depth;
			+	public boolean capturing;
			+	public String label;
			+	public String holder;

			+	public World(int size, String holder) {
			+		this.holder = holder;
			+	}

				public void start() {
			+		new World(0, "held");
				}

				public String holder() {
			-		return null;
			+		return holder;
				}

				public World(long seed) {
			+		this("seeded");
				}

			+	public World(String label) {
			+		this.label = label;
			+	}

				public void rename() {
			+		label = "renamed";
				}

				public void copy() {
			+		new World("copied");
				}

				public String label() {
			-		return null;
			+		return label;
				}

				public World() {
			+		stack = new java.util.ArrayDeque<>();
				}

				public World(int size) {
			+		stack = new java.util.ArrayDeque<>(size);
				}

				public void push() {
			+		stack.push("a");
				}

				public void pop() {
			+		stack.pop();
				}

				public void writeOne() {
			+		twice = "1";
				}

				public void writeTwo() {
			+		twice = "2";
				}

				public String readTwice() {
			-		return null;
			+		return twice;
				}

			+	public String toString() {
			+		return twice;
			+	}

				public void put() {
			+		fill();
				}

			+	private void fill() {
			+		deeper();
			+	}

			+	private void deeper() {
			+		viaAdded = "v";
			+	}

				public String take() {
			-		return null;
			+		return look();
				}

			+	private String look() {
			+		return viaAdded;
			+	}

				public void load() {
			+		outside = "loaded";
				}

			+	public void set(String value) {
			+		outside = value;
			+	}

				public String show() {
			-		return null;
			+		return outside;
				}

				public void useOne() {
			+		lookup();
				}

				public void useTwo() {
			+		lookup();
				}

			+	private String lookup() {
			+		if (lazy == null) lazy = "l";
			+		return lazy;
			+	}

				public void deepenOne() {
			+		depth++;
			+		depth--;
				}

				public void deepenTwo() {
			+		depth++;
			+		depth--;
				}

				public void capture() {
			+		capturing = true;
			+		change();
			+		capturing = false;
				}

				public void change() {
			+		if (capturing) return;
				}

				public String potted;
				public String kept;
			+	public java.util.function.Supplier<String> delegate;
			+	public String marked;

				public void plant(String what) {
			-		potted = what;
			+		potted = null;
			+		delegate = () -> what;
				}

				public void replant(String what) {
					potted = what;
			+		marked = what;
				}

				public void clear() {
			-		potted = null;
				}

				public String potted() {
			-		return potted;
			+		return delegate.get();
				}

				public boolean isEmpty() {
			-		return potted == null;
			+		return potted() == null;
				}

				public int stillReads() {
			-		return potted.length();
			+		return potted.hashCode();
				}

				public void keep(String what) {
			-		kept = what;
			+		assign(what);
				}

			+	private void assign(String what) {
			+		kept = what;
			+	}

				public String kept() {
			-		return kept;
			+		return "";
				}

			-	public int range;
			+	public java.util.function.IntSupplier ranges;

				public void widen(int by) {
			-		range = by;
			+		ranges = () -> by;
				}

				public int range() {
			-		return range;
			+		return ranges.getAsInt();
				}

			-	public Integer tenant;
			+	public Number tenant;

				public World(Integer tenant) {
			-		this.tenant = tenant;
			+		this((Number) tenant);
				}

			+	public World(Number tenant) {
			+		this.tenant = tenant;
			+	}

				public int rent() {
			-		return tenant.intValue();
			+		return tenant.intValue();
				}
			}
			""";

	private static final List<String> CHANGED = List.of(CONSTRUCTOR, OTHER_CONSTRUCTOR, "push()V", "pop()V", "writeOne()V", "writeTwo()V",
			"readTwice()Ljava/lang/String;", "put()V", "take()Ljava/lang/String;", "load()V", "show()Ljava/lang/String;", "useOne()V", "useTwo()V",
			"deepenOne()V", "deepenTwo()V", "capture()V", "change()V", DELEGATING, "copy()V", "rename()V",
			"label()Ljava/lang/String;", "start()V", "holder()Ljava/lang/String;", "plant(Ljava/lang/String;)V",
			"replant(Ljava/lang/String;)V", "clear()V", "potted()Ljava/lang/String;", "isEmpty()Z", "stillReads()I", "keep(Ljava/lang/String;)V",
			"kept()Ljava/lang/String;", "widen(I)V", "range()I", "<init>(Ljava/lang/Integer;)V", "rent()I");
	private static final List<String> ADDED = List.of("fill()V", "deeper()V", "look()Ljava/lang/String;", "set(Ljava/lang/String;)V",
			"lookup()Ljava/lang/String;", ADDED_CONSTRUCTOR,
			"<init>(ILjava/lang/String;)V", "assign(Ljava/lang/String;)V", OF_ANOTHER_TYPE);

	private static Map<String, List<List<String>>> needs;

	private static String side(String source, char kept) {
		return Arrays.stream(source.split("\n"))
				.filter(line -> !line.startsWith("+") && !line.startsWith("-") || line.charAt(0) == kept)
				.map(line -> line.startsWith("+") || line.startsWith("-") ? line.substring(1) : line)
				.collect(Collectors.joining("\n"));
	}

	private static List<Listing.Method> listing() {
		List<Listing.Method> methods = new ArrayList<>();
		// The build calls a constructor required where it sets the value itself.
		CHANGED.forEach(method -> methods.add(new Listing.Method(WORLD, method, Listing.Kind.CHANGED,
				method.equals(CONSTRUCTOR) || method.equals(OTHER_CONSTRUCTOR))));
		ADDED.forEach(method -> methods.add(new Listing.Method(WORLD, method, Listing.Kind.ADDED, false)));
		methods.add(new Listing.Method(WORLD, "toString()Ljava/lang/String;", Listing.Kind.OVERRIDES, false));
		return methods;
	}

	private static Map<String, List<List<String>>> needs(List<Listing.Method> methods) throws IOException {
		return needs(SOURCE, methods);
	}

	private static Map<String, List<List<String>>> needs(String source, List<Listing.Method> methods) throws IOException {
		Game game = new Game(Vocabulary.NEOFORGE, Compiled.compile(Map.of(WORLD, side(source, '-')), Map.of()),
				new PatchedClasses(Compiled.compile(Map.of(WORLD, side(source, '+')), Map.of()), Set.of(), Map.of()), Map.of());
		return HookSeams.of(game, new Listing(methods), Set.of(), Set.of()).needs();
	}

	@BeforeAll
	static void run() throws IOException {
		needs = needs(listing());
	}

	/** The groups of a method of the world, by the methods' names. */
	private static List<List<String>> groups(String method) {
		List<List<String>> groups = needs.get(WORLD + "#" + method);
		return groups == null ? null
				: groups.stream().map(group -> group.stream().map(one -> one.substring(WORLD.length() + 1)).toList()).toList();
	}

	@Test
	void whatIsPutOnAStackAndTakenOffRelyOnEachOtherAndOnWhatMakesIt() {
		assertEquals(List.of(List.of(CONSTRUCTOR), List.of(OTHER_CONSTRUCTOR), List.of("push()V")), groups("pop()V"));
		assertEquals(List.of(List.of(CONSTRUCTOR), List.of(OTHER_CONSTRUCTOR), List.of("pop()V")), groups("push()V"));
	}

	@Test
	void oneOfAFieldsWritersIsEnoughAndAnOverrideReliesAsWell() {
		assertEquals(List.of(List.of("writeOne()V", "writeTwo()V")), groups("readTwice()Ljava/lang/String;"));
		assertEquals(List.of(List.of("writeOne()V", "writeTwo()V")), groups("toString()Ljava/lang/String;"));
		assertNull(groups("writeOne()V"));
	}

	@Test
	void whatAnAddedMethodTouchesCountsForTheHooksThatCallIt() {
		assertEquals(List.of(List.of("look()Ljava/lang/String;"), List.of("put()V")), groups("take()Ljava/lang/String;"));
		ADDED.stream().filter(added -> !added.equals(OF_ANOTHER_TYPE)).forEach(added -> assertNull(groups(added), added));
	}

	@Test
	void aPrivateHelperIsLoadedWithEachHookThatRunsItAlsoThroughAnother() {
		assertEquals(List.of(List.of("deeper()V"), List.of("fill()V")), groups("put()V"));
		assertEquals(List.of(List.of("lookup()Ljava/lang/String;")), groups("useTwo()V"));
	}

	/**
	 * What the game's constructor makes lacks the value without it, so it is needed by itself, though the listing doesn't
	 * say it is required where it only hands on to the added one.
	 *
	 * <p>Who makes an object with an added constructor gives that one its values: the objects made without it have them from
	 * the game's own constructors.
	 */
	@Test
	void makingAnObjectWithAnAddedConstructorIsNoWritingForOthers() {
		assertEquals(List.of(List.of(DELEGATING), List.of("rename()V")), groups("label()Ljava/lang/String;"));
	}

	@Test
	void whereNoConstructorSetsTheFieldWhoMakesTheObjectIsWhatItsReadersRelyOn() {
		assertEquals(List.of(List.of("start()V")), groups("holder()Ljava/lang/String;"));
	}

	/** An added method that no hook calls is not a writer that keeps the others away. */
	@Test
	void aWriterThatNoHookCallsIsInNoGroup() {
		assertEquals(List.of(List.of("load()V")), groups("show()Ljava/lang/String;"));
	}

	@Test
	void aCacheOrACounterIsNothingToRelyOn() {
		// Each only needs the helper it calls, not the other user of it.
		assertEquals(List.of(List.of("lookup()Ljava/lang/String;")), groups("useOne()V"));
		assertNull(groups("deepenOne()V"));
		assertNull(groups("deepenTwo()V"));
	}

	@Test
	void whoTurnsAFlagOnAlsoReliesOnWhoReadsIt() {
		assertEquals(List.of(List.of("capture()V")), groups("change()V"));
		assertEquals(List.of(List.of("change()V")), groups("capture()V"));
	}

	/** The hook leaves the game's field empty, so whoever read it there has to read it the platform's way. */
	@Test
	void whoTakesAValueOutOfAGamesFieldReliesOnEveryHookThatNoLongerReadsItThere() {
		assertEquals(List.of(List.of("isEmpty()Z"), List.of("potted()Ljava/lang/String;")), groups("plant(Ljava/lang/String;)V"));
		assertEquals(List.of(List.of("plant(Ljava/lang/String;)V")), groups("potted()Ljava/lang/String;"));
	}

	@Test
	void aFieldThePlatformHasNoLongerIsEmptiedAsWell() {
		assertEquals(List.of(List.of("range()I")), groups("widen(I)V"));
	}

	/** As the buttons of the recipe book, which NeoForge makes a class that is told what it belongs to. */
	@Test
	void theObjectAroundAnInnerClassIsAFieldThatAHookCanEmptyToo() throws IOException {
		String constructor = "<init>(Lnet/minecraft/World;)V";
		String reader = "world()Lnet/minecraft/World;";
		Map<String, List<List<String>>> needs = needs("""
				package net.minecraft;
				public class World {
				-	public class Button {
				+	public static class Button {
				+		private final World parent;
				-		public Button() {
				+		public Button(World parent) {
				+			this.parent = parent;
						}
						public World world() {
				-			return World.this;
				+			return parent;
						}
					}
				}
				""", List.of(new Listing.Method(WORLD + "$Button", constructor, Listing.Kind.CHANGED, true),
				new Listing.Method(WORLD + "$Button", reader, Listing.Kind.CHANGED, false)));
		assertEquals(List.of(List.of(WORLD + "$Button#" + reader)), needs.get(WORLD + "$Button#" + constructor));
		assertEquals(List.of(List.of(WORLD + "$Button#" + constructor)), needs.get(WORLD + "$Button#" + reader));
	}

	/** What it makes has nothing in the game's field, which a method that stays the game's would read. */
	@Test
	void anAddedConstructorThatFillsAFieldOfAnotherTypeReliesOnEveryHookThatReadsThatOne() {
		assertEquals(List.of(List.of("rent()I")), groups(OF_ANOTHER_TYPE));
		assertEquals(List.of(List.of("<init>(Ljava/lang/Integer;)V")), groups("rent()I"));
		assertEquals(List.of(List.of(OF_ANOTHER_TYPE), List.of("rent()I")), groups("<init>(Ljava/lang/Integer;)V"));
	}

	@Test
	void aHookThatStillFillsTheFieldOrOnlyEmptiedItAsTheGameDidTakesNothingAway() {
		assertNull(groups("replant(Ljava/lang/String;)V"));
		assertNull(groups("clear()V"));
		// The value is put there by a method the hook calls, which it is a group of its own for.
		assertEquals(List.of(List.of("assign(Ljava/lang/String;)V")), groups("keep(Ljava/lang/String;)V"));
	}

	@Test
	void noGroupHoldsItsOwnHookAndTheOrderOfTheListingDoesntMatter() throws IOException {
		needs.forEach((hook, groups) -> groups.forEach(group -> assertEquals(false, group.contains(hook), hook)));
		assertEquals(new ArrayList<>(needs.keySet()), needs.keySet().stream().sorted().toList());
		List<Listing.Method> shuffled = listing();
		Collections.reverse(shuffled);
		assertEquals(needs, needs(shuffled));
	}
}
