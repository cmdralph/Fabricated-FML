package io.github.cmdralph.fabricatedfml.core.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.TypeReference;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

class ClassRecipesTest {
	private static final String GAME = Type.getInternalName(Game.class);
	private static final String LOG = Type.getInternalName(Log.class);
	private static final String TWICE = "twice(I)I";

	/** What happened, in order. */
	public static final class Log {
		static final List<String> SAID = new ArrayList<>();

		public static void say(String what) {
			SAID.add(what);
		}
	}

	/** Stands for a class of the game. */
	public static class Game {
		public static int twice(int x) {
			int y = x * 2;
			if (y > 10) {
				Log.say("much");
				y = 10;
			}
			return y;
		}

		public static int made(int x) {
			IntSupplier one = () -> x + 1;
			return one.getAsInt();
		}
	}

	private final ClassNode game = read();

	@BeforeEach
	void forget() {
		Log.SAID.clear();
	}

	private static ClassNode read() {
		try (InputStream in = Game.class.getResourceAsStream("ClassRecipesTest$Game.class")) {
			ClassNode node = new ClassNode();
			new ClassReader(in).accept(node, ClassReader.EXPAND_FRAMES);
			return node;
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	private static MethodNode method(ClassNode node, String key) {
		return node.methods.stream().filter(method -> (method.name + method.desc).equals(key)).findFirst().orElseThrow();
	}

	private static MethodNode recipe(int access, String name, String desc, AbstractInsnNode... code) {
		MethodNode recipe = new MethodNode(access, name, desc, null, null);
		for (AbstractInsnNode insn : code) recipe.instructions.add(insn);
		recipe.maxStack = 4;
		recipe.maxLocals = 4;
		return recipe;
	}

	private static AbstractInsnNode[] say(String what) {
		return new AbstractInsnNode[] {new LdcInsnNode(what), new MethodInsnNode(Opcodes.INVOKESTATIC, LOG, "say", "(Ljava/lang/String;)V", false)};
	}

	/** Says something and then does all the game does, but for its first instructions. */
	private MethodNode saying(String what, int without) {
		AbstractInsnNode[] say = say(what);
		return recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "twice", "(I)I", say[0], say[1],
				Recipe.copy(TWICE, without, Recipe.code(method(game, TWICE)).size()));
	}

	private Map<String, String> apply(ClassNode target, MethodNode... recipes) {
		return new ClassPatcher(target).apply(ClassRecipes.read(ClassRecipes.write(game, List.of(recipes), List.of())), method -> true);
	}

	private static int run(ClassNode node, String name, int argument) throws ReflectiveOperationException {
		return run(node, name, argument, ClassWriter.COMPUTE_FRAMES);
	}

	/** @param flags for the writer: 0 keeps the recipes' frames, which the JVM then checks the jumps against */
	private static int run(ClassNode node, String name, int argument, int flags) throws ReflectiveOperationException {
		ClassWriter writer = new ClassWriter(flags);
		node.accept(writer);
		byte[] data = writer.toByteArray();
		Class<?> type = new ClassLoader(ClassRecipesTest.class.getClassLoader()) {
			Class<?> define() {
				return defineClass(null, data, 0, data.length);
			}
		}.define();
		return (Integer) type.getMethod(name, int.class).invoke(null, argument);
	}

	private static void insert(ClassNode node, int before, String what) {
		insert(node, TWICE, before, what);
	}

	private static void insert(ClassNode node, String key, int before, String what) {
		MethodNode method = method(node, key);
		InsnList code = new InsnList();
		for (AbstractInsnNode insn : say(what)) code.add(insn);
		method.instructions.insertBefore(Recipe.code(method).get(before), code);
	}

	@Test
	void theGamesCodeRunsWithWhatThePlatformAdds() throws ReflectiveOperationException {
		assertEquals(Map.of(), apply(game, saying("first", 0)));
		assertEquals(10, run(game, "twice", 20));
		assertEquals(List.of("first", "much"), Log.SAID);
		assertEquals(6, run(game, "twice", 3));
	}

	@Test
	void theFileHoldsNoneOfTheGamesCode() {
		String file = new String(ClassRecipes.write(game, List.of(saying("first", 0)), List.of()), StandardCharsets.ISO_8859_1);
		assertTrue(file.contains("first"));
		assertFalse(file.contains("much"));
	}

	@Test
	void onlyWhatIsWantedChanges() throws ReflectiveOperationException {
		ClassRecipes recipes = ClassRecipes.read(ClassRecipes.write(game, List.of(saying("first", 0)), List.of()));
		assertEquals(Set.of(TWICE), recipes.methods());
		assertEquals(Map.of(), new ClassPatcher(game).apply(recipes, method -> false));
		run(game, "twice", 3);
		assertEquals(List.of(), Log.SAID);
	}

	private static ClassNode declaring(int kind, String... methods) {
		ClassNode node = new ClassNode();
		node.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER | Opcodes.ACC_ABSTRACT | kind, "game/Kind", null, "java/lang/Object", null);
		for (String name : methods) node.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, "()I", null, null);
		return node;
	}

	private static MethodNode answering(String name) {
		return recipe(Opcodes.ACC_PUBLIC, name, "()I", new InsnNode(Opcodes.ICONST_1), new InsnNode(Opcodes.IRETURN));
	}

	/** Else a mod can't add a constant to it, which has none of the bodies that the game's constants have. */
	@Test
	void anEnumWhoseMethodsAllGetABodyIsNoLongerAbstract() {
		ClassNode type = declaring(Opcodes.ACC_ENUM, "first", "second");
		ClassRecipes one = ClassRecipes.read(ClassRecipes.write(type, List.of(answering("first")), List.of()));
		ClassRecipes both = ClassRecipes.read(ClassRecipes.write(type, List.of(answering("first"), answering("second")), List.of()));

		assertEquals(Map.of(), new ClassPatcher(type).apply(one, method -> true));
		assertTrue((type.access & Opcodes.ACC_ABSTRACT) != 0, "its second method has no body");

		type = declaring(Opcodes.ACC_ENUM, "first", "second");
		assertEquals(Map.of(), new ClassPatcher(type).apply(both, method -> true));
		assertEquals(0, type.access & Opcodes.ACC_ABSTRACT);
	}

	@Test
	void aClassThatIsNoEnumStaysAbstract() {
		ClassNode type = declaring(0, "first");
		ClassRecipes recipes = ClassRecipes.read(ClassRecipes.write(type, List.of(answering("first")), List.of()));
		assertEquals(Map.of(), new ClassPatcher(type).apply(recipes, method -> true));
		assertTrue((type.access & Opcodes.ACC_ABSTRACT) != 0);
	}

	@Test
	void whatTheLoaderPutIntoAMethodStays() throws ReflectiveOperationException {
		int size = Recipe.code(method(game, TWICE)).size();
		for (int at = 0; at < size; at++) {
			ClassNode target = read();
			insert(target, at, "loader");
			assertEquals(Map.of(), apply(target, saying("first", 0)), "put before instruction " + at);
		}
		ClassNode target = read();
		insert(target, 0, "loader");
		apply(target, saying("first", 0));
		assertEquals(10, run(target, "twice", 20));
		assertEquals(List.of("first", "loader", "much"), Log.SAID);
	}

	@Test
	void whatTheLoaderPutIntoAMethodIsNotLost() throws ReflectiveOperationException {
		ClassNode target = read();
		insert(target, 1, "loader");
		MethodNode without = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "twice", "(I)I", new InsnNode(Opcodes.ICONST_1), new InsnNode(Opcodes.IRETURN));
		assertEquals(Set.of(TWICE), apply(target, without).keySet());
		assertEquals(6, run(target, "twice", 3));
		assertEquals(List.of("loader"), Log.SAID);
		assertEquals(Map.of(), apply(game, without), "the game's own code may go");
		assertEquals(1, run(game, "twice", 3));
	}

	/** Where the game's code after "much" begins, which the jump past it leads to. */
	private static final int JOIN = 11;

	/**
	 * The platform's method: the game's up to {@link #JOIN} with a jump of the recipe's own or the game's, a frame there,
	 * and what comes behind it.
	 */
	private MethodNode joining(boolean own, AbstractInsnNode... behind) {
		LabelNode join = new LabelNode();
		List<AbstractInsnNode> code = new ArrayList<>();
		if (own) {
			JumpInsnNode jump = (JumpInsnNode) Recipe.code(method(game, TWICE)).get(6);
			code.add(Recipe.copy(TWICE, 0, 6));
			code.add(new JumpInsnNode(jump.getOpcode(), join));
			code.add(Recipe.copy(TWICE, 7, JOIN));
		} else {
			code.add(Recipe.copy(TWICE, 0, JOIN));
		}
		code.add(join);
		code.add(new FrameNode(Opcodes.F_NEW, 2, new Object[] {Opcodes.INTEGER, Opcodes.INTEGER}, 0, new Object[0]));
		code.addAll(List.of(behind));
		return recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "twice", "(I)I", code.toArray(AbstractInsnNode[]::new));
	}

	/** A loader's call at the target of a jump runs whichever way that is reached. */
	@Test
	void whatTheLoaderPutAtAJumpTargetStaysThere() throws ReflectiveOperationException {
		int size = Recipe.code(method(game, TWICE)).size();
		AbstractInsnNode[] say = say("neo");
		MethodNode atTheJoin = joining(true, say[0], say[1], Recipe.copy(TWICE, JOIN, size));
		AbstractInsnNode[] end = say("end");
		// The jump is the game's, so the frame has to be where it leads.
		MethodNode elsewhere = joining(false, Recipe.copy(TWICE, JOIN, size - 1), end[0], end[1], Recipe.copy(TWICE, size - 1, size));
		for (MethodNode platforms : List.of(atTheJoin, elsewhere)) {
			Log.SAID.clear();
			ClassNode target = read();
			insert(target, JOIN, "loader");
			assertEquals(Map.of(), apply(target, platforms));
			assertEquals(6, run(target, "twice", 3, 0));
			assertEquals(10, run(target, "twice", 20, 0));
			assertEquals(platforms == atTheJoin ? List.of("neo", "loader", "much", "neo", "loader") : List.of("loader", "end", "much", "loader", "end"),
					Log.SAID);
		}
	}

	/** It goes with the instruction the jump leads to, so a method without that one would lose it. */
	@Test
	void whatTheLoaderPutAtAJumpTargetIsNotLost() throws ReflectiveOperationException {
		ClassNode target = read();
		insert(target, JOIN, "loader");
		assertEquals(Map.of(TWICE, "What was added after instruction " + JOIN + " of " + TWICE + " would be lost"),
				apply(target, joining(true, new InsnNode(Opcodes.ICONST_5), new InsnNode(Opcodes.IRETURN))));
		assertEquals(6, run(target, "twice", 3));
		assertEquals(List.of("loader"), Log.SAID);
	}

	/** A copy takes no frames along, so added code that branches would not verify. */
	@Test
	void whatTheLoaderPutInThatBranchesKeepsTheMethodAsItIs() {
		ClassNode target = read();
		LabelNode behind = new LabelNode();
		InsnList code = new InsnList();
		code.add(new VarInsnNode(Opcodes.ILOAD, 0));
		code.add(new JumpInsnNode(Opcodes.IFLE, behind));
		for (AbstractInsnNode insn : say("loader")) code.add(insn);
		code.add(behind);
		code.add(new FrameNode(Opcodes.F_NEW, 1, new Object[] {Opcodes.INTEGER}, 0, new Object[0]));
		method(target, TWICE).instructions.insert(code);
		assertEquals(Map.of(TWICE, "Something else has changed " + TWICE + " of " + GAME), apply(target, saying("first", 0)));
	}

	/** A recipe may take an instruction or two from any method of the class. */
	@Test
	void whatTheLoaderPutIntoAMethodOthersCopyFromIsThereOnce() throws ReflectiveOperationException {
		int size = Recipe.code(method(game, TWICE)).size();
		MethodNode made = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "made", "(I)I", Recipe.copy(TWICE, 0, size - 1), Recipe.copy(TWICE, size - 1, size));
		MethodNode end = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "made", "(I)I", new InsnNode(Opcodes.ICONST_5), Recipe.copy(TWICE, size - 1, size));
		ClassNode target = read();
		insert(target, 1, "loader");
		assertEquals(Map.of(), apply(target, end), "what is copied has nothing added to it");
		assertEquals(5, run(target, "made", 3));
		assertEquals(List.of(), Log.SAID);
		run(target, "twice", 3);
		assertEquals(List.of("loader"), Log.SAID, "and the other method keeps it");

		ClassNode twice = read();
		insert(twice, 1, "loader");
		assertEquals(Map.of("made(I)I", "What was added after instruction 0 of " + TWICE + " would be there twice"), apply(twice, made));
	}

	/** The platform's compiler may give a lambda of the game's another name: what was added to it goes along. */
	@Test
	void whatTheLoaderPutIntoALambdaGoesWhereItsCodeGoes() throws ReflectiveOperationException {
		MethodNode made = method(game, "made(I)I");
		InvokeDynamicInsnNode making = (InvokeDynamicInsnNode) Recipe.code(made).stream().filter(InvokeDynamicInsnNode.class::isInstance).findFirst().orElseThrow();
		Handle lambda = (Handle) making.bsmArgs[1];
		String key = lambda.getName() + lambda.getDesc();
		int at = Recipe.code(made).indexOf(making);
		int all = Recipe.code(made).size();
		int size = Recipe.code(method(game, key)).size();
		InvokeDynamicInsnNode renamed = new InvokeDynamicInsnNode(making.name, making.desc, making.bsm, making.bsmArgs[0],
				new Handle(lambda.getTag(), GAME, "lambda$renamed", lambda.getDesc(), lambda.isInterface()), making.bsmArgs[2]);
		MethodNode host = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "made", "(I)I", Recipe.copy("made(I)I", 0, at), renamed, Recipe.copy("made(I)I", at + 1, all));
		int synthetic = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC;

		ClassNode target = read();
		insert(target, key, 1, "loader");
		assertEquals(Map.of(), apply(target, host, recipe(synthetic, "lambda$renamed", lambda.getDesc(), Recipe.copy(key, 0, size))));
		assertEquals(5, run(target, "made", 4));
		assertEquals(List.of("loader"), Log.SAID);

		ClassNode less = read();
		insert(less, key, 1, "loader");
		MethodNode other = recipe(synthetic, "lambda$renamed", lambda.getDesc(), new InsnNode(Opcodes.ICONST_5), Recipe.copy(key, size - 1, size));
		assertEquals(Map.of("made(I)I", "What was added after instruction 0 of " + key + " would be lost"), apply(less, host, other));
	}

	@Test
	void aMethodThatIsNotTheOneKnownStaysAsItIs() throws ReflectiveOperationException {
		List<Consumer<MethodNode>> changes = List.of(
				method -> method.instructions.set(Recipe.code(method).get(1), new InsnNode(Opcodes.ICONST_3)),
				method -> method.instructions.insert(new IincInsnNode(0, 1)),
				method -> method.instructions.remove(Recipe.code(method).get(3)),
				method -> method.maxLocals++);
		// One more instruction at the front is what a loader could have added; two changes aren't.
		changes.get(0).andThen(changes.get(1)).accept(method(game, TWICE));
		ClassNode fresh = read();
		Map<String, String> refused = new ClassPatcher(game).apply(ClassRecipes.read(ClassRecipes.write(fresh, List.of(saying("first", 0)), List.of())), method -> true);
		assertEquals(Map.of(TWICE, "Something else has changed " + TWICE + " of " + GAME), refused);
		assertEquals(10, run(game, "twice", 3), "three times (3 + 1), no more than 10");
		assertEquals(List.of("much"), Log.SAID);
		for (Consumer<MethodNode> change : List.of(changes.get(0), changes.get(2))) {
			ClassNode target = read();
			change.accept(method(target, TWICE));
			assertEquals(1, new ClassPatcher(target).apply(ClassRecipes.read(ClassRecipes.write(fresh, List.of(saying("first", 0)), List.of())), method -> true).size());
		}
		ClassNode target = read();
		changes.get(1).andThen(changes.get(3)).accept(method(target, TWICE));
		assertEquals(1, new ClassPatcher(target).apply(ClassRecipes.read(ClassRecipes.write(fresh, List.of(saying("first", 0)), List.of())), method -> true).size(),
				"code that needs a variable more may take one the recipe uses");
	}

	@Test
	void aRecipeThatDoesNotFitChangesNothing() throws ReflectiveOperationException {
		// The jump past "much" leads to an instruction that isn't copied.
		int size = Recipe.code(method(game, TWICE)).size();
		MethodNode broken = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "twice", "(I)I", Recipe.copy(TWICE, 0, size - 2), new InsnNode(Opcodes.ICONST_0),
				new InsnNode(Opcodes.IRETURN));
		assertEquals(Set.of(TWICE), apply(game, broken).keySet());
		assertEquals(6, run(game, "twice", 3));
	}

	@Test
	void jumpsOfTheRecipeAndOfTheGameMeet() throws ReflectiveOperationException {
		LabelNode end = new LabelNode();
		AbstractInsnNode[] say = say("small");
		MethodNode recipe = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "twice", "(I)I", new VarInsnNode(Opcodes.ILOAD, 0),
				new JumpInsnNode(Opcodes.IFGT, end), say[0], say[1], end, Recipe.copy(TWICE, 0, Recipe.code(method(game, TWICE)).size()));
		assertEquals(Map.of(), apply(game, recipe));
		assertEquals(-2, run(game, "twice", -1));
		assertEquals(10, run(game, "twice", 9));
		assertEquals(List.of("small", "much"), Log.SAID);
	}

	@Test
	void aMethodBringsItsLambdasAlong() throws ReflectiveOperationException {
		MethodNode made = method(game, "made(I)I");
		InvokeDynamicInsnNode making = (InvokeDynamicInsnNode) Recipe.code(made).stream().filter(InvokeDynamicInsnNode.class::isInstance).findFirst().orElseThrow();
		Handle lambda = (Handle) making.bsmArgs[1];
		String own = "lambda$made$platform";
		InvokeDynamicInsnNode ours = new InvokeDynamicInsnNode(making.name, making.desc, making.bsm, making.bsmArgs[0],
				new Handle(lambda.getTag(), GAME, own, lambda.getDesc(), lambda.isInterface()), making.bsmArgs[2]);
		int at = Recipe.code(made).indexOf(making);
		MethodNode host = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "made", "(I)I", Recipe.copy("made(I)I", 0, at), ours,
				Recipe.copy("made(I)I", at + 1, Recipe.code(made).size()));
		AbstractInsnNode[] say = say("asked");
		int size = Recipe.code(method(game, lambda.getName() + lambda.getDesc())).size();
		MethodNode body = recipe(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, own, lambda.getDesc(), say[0], say[1],
				Recipe.copy(lambda.getName() + lambda.getDesc(), 0, size));
		ClassRecipes recipes = ClassRecipes.read(ClassRecipes.write(game, List.of(host, body), List.of()));
		assertEquals(Set.of("made(I)I"), recipes.methods());

		ClassNode without = read();
		new ClassPatcher(without).apply(recipes, method -> false);
		assertEquals(read().methods.size(), without.methods.size());

		assertEquals(Map.of(), new ClassPatcher(game).apply(recipes, method -> true));
		assertEquals(5, run(game, "made", 4));
		assertEquals(List.of("asked"), Log.SAID);
	}

	@Test
	void aFileThatCopiesNothingCanBeRead() throws ReflectiveOperationException {
		MethodNode more = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "more", "(I)I", new VarInsnNode(Opcodes.ILOAD, 0),
				new InsnNode(Opcodes.IRETURN));
		assertEquals(Map.of(), apply(game, more));
		assertEquals(3, run(game, "more", 3));
	}

	@Test
	void aMethodTheGameDoesNotHaveIsAdded() throws ReflectiveOperationException {
		MethodNode more = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "more", "(I)I", new IincInsnNode(0, 1),
				Recipe.copy(TWICE, 0, Recipe.code(method(game, TWICE)).size()));
		assertEquals(Map.of(), apply(game, more));
		assertEquals(8, run(game, "more", 3));
		assertEquals(6, run(game, "twice", 3));
	}

	/** Mixins, data fixers and whoever asks by reflection look at these. */
	@Test
	void aMethodTheGameDoesNotHaveKeepsWhatItIsMarkedWith() throws ReflectiveOperationException {
		MethodNode more = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "more", "(I)I", new VarInsnNode(Opcodes.ILOAD, 0),
				new InsnNode(Opcodes.IRETURN));
		more.visitAnnotation("Lmark/Seen;", true);
		more.visitAnnotation("Lmark/Unseen;", false);
		more.visitTypeAnnotation(TypeReference.newTypeReference(TypeReference.METHOD_RETURN).getValue(), null, "Lmark/OfTheType;", true);
		more.visitTypeAnnotation(TypeReference.newTypeReference(TypeReference.METHOD_RETURN).getValue(), null, "Lmark/OfTheTypeToo;", false);
		more.visitParameter("amount", Opcodes.ACC_FINAL);
		more.visitParameterAnnotation(0, "Lmark/OfTheParameter;", true);
		more.visitParameterAnnotation(0, "Lmark/OfTheParameterToo;", false);
		more.annotationDefault = 1;
		MethodNode twice = saying("first", 0);
		twice.visitAnnotation("Lmark/NotTheGames;", true);
		method(game, TWICE).visitAnnotation("Lmark/TheGames;", true);

		assertEquals(Map.of(), apply(game, more, twice));
		MethodNode added = method(game, "more(I)I");
		assertEquals("Lmark/Seen;", added.visibleAnnotations.get(0).desc);
		assertEquals("Lmark/Unseen;", added.invisibleAnnotations.get(0).desc);
		assertEquals("Lmark/OfTheType;", added.visibleTypeAnnotations.get(0).desc);
		assertEquals("Lmark/OfTheTypeToo;", added.invisibleTypeAnnotations.get(0).desc);
		assertEquals("amount", added.parameters.get(0).name);
		assertEquals("Lmark/OfTheParameter;", added.visibleParameterAnnotations[0].get(0).desc);
		assertEquals("Lmark/OfTheParameterToo;", added.invisibleParameterAnnotations[0].get(0).desc);
		assertEquals(1, added.annotationDefault);
		assertEquals(3, run(game, "more", 3));
		assertEquals(List.of("Lmark/TheGames;"), method(game, TWICE).visibleAnnotations.stream().map(one -> one.desc).toList());
	}

	/** A variable's range in the game's code must not end before it starts where its instructions are copied in another order. */
	@Test
	void piecesCopiedInAnotherOrderKeepTheirVariables() throws ReflectiveOperationException {
		MethodNode order = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "order", "(I)I", null, null);
		LabelNode start = new LabelNode();
		LabelNode end = new LabelNode();
		List.of(new VarInsnNode(Opcodes.ILOAD, 0), new VarInsnNode(Opcodes.ISTORE, 1), start, new IincInsnNode(1, 1), new IincInsnNode(1, 2), end,
				new VarInsnNode(Opcodes.ILOAD, 1), new InsnNode(Opcodes.IRETURN)).forEach(order.instructions::add);
		order.localVariables = new ArrayList<>(List.of(new LocalVariableNode("sum", "I", null, start, end, 1)));
		order.maxStack = 1;
		order.maxLocals = 2;
		game.methods.add(order);
		MethodNode swapped = recipe(order.access, "order", "(I)I", Recipe.copy("order(I)I", 0, 2), Recipe.copy("order(I)I", 3, 4),
				Recipe.copy("order(I)I", 2, 3), Recipe.copy("order(I)I", 4, 6));

		assertEquals(Map.of(), apply(game, swapped));
		assertEquals(8, run(game, "order", 5));
		MethodNode cooked = method(game, "order(I)I");
		// The virtual machine refuses a range that ends before it starts.
		cooked.localVariables.forEach(variable -> assertTrue(cooked.instructions.indexOf(variable.start) < cooked.instructions.indexOf(variable.end),
				variable.name + " ends before it starts"));
		for (AbstractInsnNode insn : cooked.instructions) {
			if (!(insn instanceof IincInsnNode)) continue;
			int at = cooked.instructions.indexOf(insn);
			assertTrue(cooked.localVariables.stream().anyMatch(variable -> variable.name.equals("sum")
					&& cooked.instructions.indexOf(variable.start) < at && at < cooked.instructions.indexOf(variable.end)), "each use has its name");
		}
	}

	/** A name of the recipe's table is read from the game's, and a variable is left out where no entry there says it. */
	@Test
	void namesAreReadFromTheGamesTable() throws ReflectiveOperationException {
		List<LocalVariableNode> table = method(game, TWICE).localVariables;
		int y = table.stream().map(variable -> variable.name).toList().indexOf("y");
		LabelNode start = new LabelNode();
		LabelNode end = new LabelNode();
		MethodNode more = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "more", "(I)I", start,
				Recipe.copy(TWICE, 0, Recipe.code(method(game, TWICE)).size()), end);
		more.localVariables = List.of(new LocalVariableNode(Recipe.gameName(TWICE, y), "I", null, start, end, 1),
				new LocalVariableNode(Recipe.gameName(TWICE, table.size()), "I", null, start, end, 2),
				new LocalVariableNode("own", "I", null, start, end, 3));

		assertEquals(Map.of(), apply(game, more));
		assertEquals(List.of("y", "own"), method(game, "more(I)I").localVariables.stream().map(variable -> variable.name).toList());
		assertEquals(6, run(game, "more", 3));
	}

	@Test
	void theFirstRecipeOfAMethodCountsAndEachStartsFromTheGames() throws ReflectiveOperationException {
		ClassRecipes hooks = ClassRecipes.read(ClassRecipes.write(game, List.of(saying("hook", 0)), List.of()));
		MethodNode more = recipe(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "more", "(I)I",
				Recipe.copy(TWICE, 0, Recipe.code(method(game, TWICE)).size()));
		ClassRecipes members = ClassRecipes.read(ClassRecipes.write(game, List.of(saying("member", 0), more),
				List.of(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "added", "I", null, 7))));

		ClassPatcher both = new ClassPatcher(game);
		assertEquals(Map.of(), both.apply(hooks, method -> true));
		assertEquals(Map.of(), both.apply(members, method -> true));
		assertEquals(1, game.fields.size());
		run(game, "twice", 3);
		run(game, "more", 3);
		assertEquals(List.of("hook"), Log.SAID);

		ClassNode without = read();
		new ClassPatcher(without).apply(members, method -> true);
		run(without, "twice", 3);
		assertEquals(List.of("hook", "member"), Log.SAID);
	}
}
