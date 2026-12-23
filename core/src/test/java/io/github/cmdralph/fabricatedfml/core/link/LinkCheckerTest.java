package io.github.cmdralph.fabricatedfml.core.link;

import static io.github.cmdralph.fabricatedfml.core.link.World.ABSTRACT;
import static io.github.cmdralph.fabricatedfml.core.link.World.FINAL;
import static io.github.cmdralph.fabricatedfml.core.link.World.INTERFACE;
import static io.github.cmdralph.fabricatedfml.core.link.World.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.link.World.PRIVATE;
import static io.github.cmdralph.fabricatedfml.core.link.World.PUBLIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.STATIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.call;
import static io.github.cmdralph.fabricatedfml.core.link.World.empty;
import static io.github.cmdralph.fabricatedfml.core.link.World.field;
import static io.github.cmdralph.fabricatedfml.core.link.World.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACONST_NULL;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ANEWARRAY;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.INSTANCEOF;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.PUTSTATIC;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.ConstantDynamic;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import io.github.cmdralph.fabricatedfml.core.bytecode.ClassIndex;

class LinkCheckerTest {
	private static final Handle BOOTSTRAP = new Handle(Opcodes.H_INVOKESTATIC, "mod/Boot", "boot", "()V", false);

	private final World world = new World();

	private static List<String> none() {
		return List.of();
	}

	@Test
	void reportsClassesTheCodeNamesThatAreNotThere() {
		world.use(code -> {
			code.visitTypeInsn(NEW, "gone/New");
			code.visitTypeInsn(ANEWARRAY, "gone/Array");
			code.visitTypeInsn(CHECKCAST, "[[Lgone/Cast;");
			code.visitTypeInsn(INSTANCEOF, "gone/Test");
			code.visitLdcInsn(Type.getObjectType("gone/Literal"));
			code.visitMultiANewArrayInsn("[[Lgone/Multi;", 1);
			code.visitFieldInsn(GETSTATIC, "gone/Fields", "x", "I");
			call(code, INVOKESTATIC, "gone/Methods", "x", "()V");
			call(code, INVOKESTATIC, "gone/Methods", "y", "()V");
			Label start = new Label();
			code.visitTryCatchBlock(start, start, start, "gone/Caught");
			code.visitLabel(start);
		});

		assertEquals(List.of("MISSING_CLASS gone/New", "MISSING_CLASS gone/Array", "MISSING_CLASS gone/Cast", "MISSING_CLASS gone/Test",
				"MISSING_CLASS gone/Literal", "MISSING_CLASS gone/Multi", "MISSING_CLASS gone/Fields", "MISSING_CLASS gone/Methods",
				"MISSING_CLASS gone/Caught"), world.problems());
		assertEquals("mod/Use.run()V", world.check("mod/Use").get(0).in());
	}

	@Test
	void saysNothingOfClassesThatLinkingNeverResolves() {
		world.add(PUBLIC, "mod/Use", OBJECT, List.of(), writer -> {
			writer.visitAnnotation("Lgone/Annotation;", true).visitEnd();
			field(writer, PUBLIC, "field", "Lgone/FieldType;");
			writer.visitMethod(PUBLIC | STATIC | Opcodes.ACC_NATIVE, "run", "(Lgone/Parameter;)Lgone/Return;",
					"<T:Lgone/Generic;>(Lgone/Parameter;)Lgone/Return;", new String[] {"gone/Thrown"}).visitEnd();
		});
		world.add(PUBLIC, "mod/Calls", OBJECT, List.of(), writer -> {
			method(writer, PUBLIC | STATIC, "take", "(Lgone/Parameter;)V", code -> code.visitInsn(Opcodes.RETURN));
			method(writer, PUBLIC | STATIC, "run", "()V", code -> {
				code.visitInsn(ACONST_NULL);
				call(code, INVOKESTATIC, "mod/Calls", "take", "(Lgone/Parameter;)V");
				code.visitTypeInsn(ANEWARRAY, "[I");
				code.visitInsn(Opcodes.RETURN);
			});
		});

		assertEquals(none(), world.problems());
		assertEquals(none(), world.problems("mod/Calls"));
	}

	@Test
	void resolvesTheClassesOfMethodTypesAndHandleTypes() {
		world.add(PUBLIC, "mod/Holder", OBJECT, List.of(), writer -> empty(writer, PUBLIC | STATIC, "take", "(Lgone/Handled;)V"));
		world.use(code -> {
			code.visitLdcInsn(Type.getMethodType("([Lgone/Parameter;I)Lgone/Return;"));
			code.visitLdcInsn(new Handle(Opcodes.H_INVOKESTATIC, "mod/Holder", "take", "(Lgone/Handled;)V", false));
		});

		assertEquals(List.of("MISSING_CLASS gone/Parameter", "MISSING_CLASS gone/Return", "MISSING_CLASS gone/Handled"), world.problems());
	}

	@Test
	void findsJdkClassesAndReportsThoseItLacks() {
		world.use(code -> {
			code.visitTypeInsn(NEW, "java/util/ArrayList");
			code.visitTypeInsn(NEW, "java/util/NoSuchList");
		});

		assertEquals(List.of("MISSING_CLASS java/util/NoSuchList"), world.problems());
	}

	@Test
	void findsTheJdkClassesOutsideTheUsualPackagesAndNothingOfTheClassPath() {
		world.use(code -> {
			for (String name : List.of("org/w3c/dom/Document", "org/xml/sax/SAXException", "com/sun/net/httpserver/HttpServer",
					"com/sun/source/tree/Tree", "org/w3c/dom/Nothing", "org/junit/jupiter/api/Assertions")) {
				code.visitLdcInsn(Type.getObjectType(name));
			}
		});

		assertEquals(List.of("MISSING_CLASS org/w3c/dom/Nothing", "MISSING_CLASS org/junit/jupiter/api/Assertions"), world.problems());
	}

	@Test
	void findsMethodsInSuperclassesAndSuperinterfaces() {
		world.add(INTERFACE | PUBLIC, "game/Named", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "label", "()V"));
		world.add(PUBLIC, "game/Base", OBJECT, List.of("game/Named"), writer -> empty(writer, PUBLIC, "tick", "()V"));
		world.type("game/Child", "game/Base");
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "game/Child", "tick", "()V");
			call(code, INVOKEVIRTUAL, "game/Child", "label", "()V");
			call(code, INVOKEINTERFACE, "game/Named", "label", "()V");
			call(code, INVOKEINTERFACE, "game/Named", "hashCode", "()I");
			call(code, INVOKEVIRTUAL, "game/Child", "tick", "(I)V");
			call(code, INVOKEINTERFACE, "game/Named", "tick", "()V");
		});

		assertEquals(List.of("MISSING_METHOD game/Child tick(I)V", "MISSING_METHOD game/Named tick()V"), world.problems());
	}

	@Test
	void doesNotInheritConstructors() {
		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "<init>", "(I)V"));
		world.type("game/Child", "game/Base");
		world.use(code -> {
			call(code, INVOKESPECIAL, "game/Base", "<init>", "(I)V");
			call(code, INVOKESPECIAL, "game/Child", "<init>", "(I)V");
		});

		assertEquals(List.of("MISSING_METHOD game/Child <init>(I)V"), world.problems());
	}

	@Test
	void reportsAMissingSupertypeInPlaceOfTheMembersItMightHold() {
		world.type("game/Broken", "gone/Base");
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "game/Broken", "first", "()V");
			call(code, INVOKEVIRTUAL, "game/Broken", "second", "()V");
			code.visitFieldInsn(GETSTATIC, "game/Broken", "third", "I");
		});

		assertEquals(List.of("MISSING_SUPERTYPE gone/Base"), world.problems());
	}

	@Test
	void treatsArraysAsObjectsWithAPublicClone() {
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "[I", "clone", "()Ljava/lang/Object;");
			call(code, INVOKEVIRTUAL, "[Ljava/lang/String;", "hashCode", "()I");
			call(code, INVOKEVIRTUAL, "[I", "size", "()I");
			call(code, INVOKEVIRTUAL, "[Lgone/Element;", "hashCode", "()I");
		});

		assertEquals(List.of("MISSING_METHOD [I size()I", "MISSING_CLASS gone/Element"), world.problems());
	}

	@Test
	void alwaysResolvesSignaturePolymorphicCalls() {
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "java/lang/invoke/MethodHandle", "invokeExact", "(IJ)Ljava/lang/String;");
			call(code, INVOKEVIRTUAL, "java/lang/invoke/VarHandle", "compareAndSet", "(Ljava/lang/Object;II)Z");
			call(code, INVOKEVIRTUAL, "java/lang/invoke/MethodHandle", "invokeSlowly", "()V");
		});

		assertEquals(List.of("MISSING_METHOD java/lang/invoke/MethodHandle invokeSlowly()V"), world.problems());
	}

	@Test
	void findsFieldsThroughInterfacesAndSuperclasses() {
		world.add(INTERFACE | PUBLIC, "game/Constants", OBJECT, List.of(), writer -> field(writer, PUBLIC | STATIC | FINAL, "MAX", "I"));
		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> field(writer, PUBLIC, "size", "I"));
		world.type("game/Child", "game/Base", "game/Constants");
		world.use(code -> {
			code.visitFieldInsn(GETSTATIC, "game/Child", "MAX", "I");
			code.visitFieldInsn(GETFIELD, "game/Child", "size", "I");
			code.visitFieldInsn(GETFIELD, "game/Child", "size", "J");
		});

		assertEquals(List.of("MISSING_FIELD game/Child size:J"), world.problems());
	}

	private void members(ClassWriter writer) {
		field(writer, PUBLIC, "open", "I");
		field(writer, World.PROTECTED, "guarded", "I");
		field(writer, 0, "local", "I");
		field(writer, PRIVATE, "hidden", "I");
		empty(writer, World.PROTECTED | STATIC, "shared", "()V");
		empty(writer, World.PROTECTED, "own", "()V");
	}

	@Test
	void refusesMembersOfAnotherPackage() {
		world.add(PUBLIC, "game/Holder", OBJECT, List.of(), this::members);
		world.use(code -> {
			for (String name : List.of("open", "guarded", "local", "hidden")) code.visitFieldInsn(GETFIELD, "game/Holder", name, "I");
		});

		assertEquals(List.of("NOT_ACCESSIBLE game/Holder guarded:I", "NOT_ACCESSIBLE game/Holder local:I",
				"NOT_ACCESSIBLE game/Holder hidden:I"), world.problems());
	}

	@Test
	void allowsPackageAndProtectedMembersWithinThePackage() {
		world.add(PUBLIC, "game/Holder", OBJECT, List.of(), this::members);
		world.use("game/Neighbour", OBJECT, code -> {
			for (String name : List.of("open", "guarded", "local", "hidden")) code.visitFieldInsn(GETFIELD, "game/Holder", name, "I");
		});

		assertEquals(List.of("NOT_ACCESSIBLE game/Holder hidden:I"), world.problems("game/Neighbour"));
	}

	@Test
	void allowsProtectedMembersToSubclassesThroughTheirOwnKind() {
		world.add(PUBLIC, "game/Holder", OBJECT, List.of(), this::members);
		world.type("game/Sibling", "game/Holder");
		world.type("mod/Deeper", "mod/Use");
		world.use("mod/Use", "game/Holder", code -> {
			code.visitFieldInsn(GETFIELD, "mod/Use", "guarded", "I");
			code.visitFieldInsn(GETFIELD, "game/Holder", "guarded", "I");
			code.visitFieldInsn(GETFIELD, "mod/Deeper", "guarded", "I");
			call(code, INVOKESTATIC, "game/Sibling", "shared", "()V");
			call(code, INVOKEVIRTUAL, "game/Sibling", "own", "()V");
		});

		assertEquals(List.of("NOT_ACCESSIBLE game/Holder own()V"), world.problems());
	}

	private void nest(boolean hostAgrees) {
		world.add(PUBLIC, "mod/Outer", OBJECT, List.of(), writer -> {
			writer.visitNestMember("mod/Outer$Inner");
			if (hostAgrees) writer.visitNestMember("mod/Outer$Other");
			field(writer, PRIVATE, "secret", "I");
			method(writer, PUBLIC, "read", "()V", code -> {
				code.visitFieldInsn(GETFIELD, "mod/Outer$Inner", "secret", "I");
				code.visitInsn(Opcodes.RETURN);
			});
		});
		world.add(PUBLIC, "mod/Outer$Inner", OBJECT, List.of(), writer -> {
			writer.visitNestHost("mod/Outer");
			field(writer, PRIVATE, "secret", "I");
		});
		world.add(PUBLIC, "mod/Outer$Other", OBJECT, List.of(), writer -> {
			writer.visitNestHost("mod/Outer");
			method(writer, PUBLIC, "read", "()V", code -> {
				code.visitFieldInsn(GETFIELD, "mod/Outer", "secret", "I");
				code.visitFieldInsn(GETFIELD, "mod/Outer$Inner", "secret", "I");
				code.visitInsn(Opcodes.RETURN);
			});
		});
	}

	@Test
	void allowsPrivateMembersBetweenNestmates() {
		nest(true);

		assertEquals(none(), world.problems("mod/Outer"));
		assertEquals(none(), world.problems("mod/Outer$Other"));
	}

	@Test
	void ignoresANestHostThatDoesNotListTheClass() {
		nest(false);

		assertEquals(List.of("NOT_ACCESSIBLE mod/Outer secret:I", "NOT_ACCESSIBLE mod/Outer$Inner secret:I"),
				world.problems("mod/Outer$Other"));
	}

	@Test
	void refusesPackagePrivateClassesOfAnotherPackage() {
		world.add(0, "game/Hidden", OBJECT, List.of(), writer -> empty(writer, PUBLIC | STATIC, "go", "()V"));
		world.use(code -> {
			code.visitTypeInsn(ANEWARRAY, "game/Hidden");
			call(code, INVOKESTATIC, "game/Hidden", "go", "()V");
		});
		world.use("game/Neighbour", OBJECT, code -> call(code, INVOKESTATIC, "game/Hidden", "go", "()V"));

		assertEquals(List.of("NOT_ACCESSIBLE game/Hidden"), world.problems());
		assertEquals(none(), world.problems("game/Neighbour"));
	}

	@Test
	void seesTheGameAsTheTweaksLeaveIt() {
		world.add(FINAL, "game/Holder", OBJECT, List.of(), this::members);
		world.tweaks.extendableClass("game/Holder");
		world.tweaks.accessibleField("game/Holder", "hidden", "I");
		world.tweaks.extendableMethod("game/Holder", "own", "()V");
		world.use("mod/Use", "game/Holder", code -> {
			code.visitFieldInsn(GETFIELD, "game/Holder", "hidden", "I");
			call(code, INVOKEVIRTUAL, "mod/Use", "own", "()V");
		});

		assertEquals(none(), world.problems());
	}

	@Test
	void refusesToWriteAFinalFieldFromOutsideItsInitialiser() {
		world.add(PUBLIC, "game/Holder", OBJECT, List.of(), writer -> field(writer, PUBLIC | STATIC | FINAL, "LIMIT", "I"));
		world.use(code -> {
			code.visitInsn(ICONST_1);
			code.visitFieldInsn(PUTSTATIC, "game/Holder", "LIMIT", "I");
			code.visitLdcInsn(new Handle(Opcodes.H_PUTSTATIC, "game/Holder", "LIMIT", "I", false));
		});

		assertEquals(List.of("NOT_ACCESSIBLE game/Holder LIMIT:I"), world.problems());

		world.tweaks.mutableField("game/Holder", "LIMIT", "I");
		assertEquals(none(), world.problems());
	}

	@Test
	void allowsFinalWritesInTheInitialiserAndInOldClassFiles() {
		for (int version : new int[] {Opcodes.V21, Opcodes.V1_8}) {
			world.add(version, PUBLIC, "mod/V" + version, OBJECT, List.of(), writer -> {
				field(writer, PUBLIC | FINAL, "size", "I");
				for (String name : List.of("<init>", "reset")) {
					method(writer, PUBLIC, name, "()V", code -> {
						code.visitVarInsn(ALOAD, 0);
						code.visitInsn(ICONST_1);
						code.visitFieldInsn(PUTFIELD, "mod/V" + version, "size", "I");
						code.visitInsn(Opcodes.RETURN);
					});
				}
			});
		}

		assertEquals(List.of("NOT_ACCESSIBLE mod/V65 size:I"), world.problems("mod/V65"));
		assertEquals("mod/V65.reset()V", world.check("mod/V65").get(0).in());
		assertEquals(none(), world.problems("mod/V52"));
	}

	@Test
	void reportsWrongStaticness() {
		world.add(PUBLIC, "game/Holder", OBJECT, List.of(), writer -> {
			field(writer, PUBLIC, "size", "I");
			field(writer, PUBLIC | STATIC, "count", "I");
			empty(writer, PUBLIC, "tick", "()V");
			empty(writer, PUBLIC | STATIC, "boot", "()V");
		});
		world.use(code -> {
			code.visitFieldInsn(GETSTATIC, "game/Holder", "size", "I");
			code.visitFieldInsn(GETFIELD, "game/Holder", "count", "I");
			call(code, INVOKESTATIC, "game/Holder", "tick", "()V");
			call(code, INVOKEVIRTUAL, "game/Holder", "boot", "()V");
			code.visitLdcInsn(new Handle(Opcodes.H_GETFIELD, "game/Holder", "count", "I", false));
			call(code, INVOKEVIRTUAL, "game/Holder", "tick", "()V");
			call(code, INVOKESTATIC, "game/Holder", "boot", "()V");
		});

		assertEquals(List.of("INCOMPATIBLE_CLASS game/Holder size:I", "INCOMPATIBLE_CLASS game/Holder count:I",
				"INCOMPATIBLE_CLASS game/Holder tick()V", "INCOMPATIBLE_CLASS game/Holder boot()V"), world.problems());
	}

	@Test
	void takesWhatMixinsAddWithoutKnowingItsStaticness() {
		world.type("game/Holder");
		world.additions.put("game/Holder", List.of("added:I", "add()V"));
		world.use(code -> {
			code.visitFieldInsn(GETSTATIC, "game/Holder", "added", "I");
			code.visitFieldInsn(GETFIELD, "game/Holder", "added", "I");
			call(code, INVOKESTATIC, "game/Holder", "add", "()V");
			call(code, INVOKEVIRTUAL, "game/Holder", "add", "()V");
		});

		assertEquals(none(), world.problems());
	}

	@Test
	void reportsAClassUsedAsAnInterfaceAndTheReverse() {
		world.add(INTERFACE | PUBLIC, "game/Face", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "go", "()V"));
		world.add(PUBLIC, "game/Body", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "go", "()V"));
		world.add(PUBLIC | ABSTRACT, "game/Shape", OBJECT, List.of(), writer -> {
		});
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "game/Face", "go", "()V");
			call(code, INVOKEINTERFACE, "game/Body", "go", "()V");
			code.visitTypeInsn(NEW, "game/Face");
			code.visitTypeInsn(NEW, "game/Shape");
			code.visitTypeInsn(NEW, "game/Body");
		});

		assertEquals(List.of("INCOMPATIBLE_CLASS game/Face go()V", "INCOMPATIBLE_CLASS game/Body go()V", "INCOMPATIBLE_CLASS game/Face",
				"INCOMPATIBLE_CLASS game/Shape"), world.problems());
	}

	@Test
	void checksTheSupertypesOfAClass() {
		world.type("game/Base");
		world.add(PUBLIC | FINAL, "game/Final", OBJECT, List.of(), writer -> {
		});
		world.add(INTERFACE | PUBLIC, "game/Face", OBJECT, List.of(), writer -> {
		});
		world.add(0, "game/Hidden", OBJECT, List.of(), writer -> {
		});
		world.add(PUBLIC, "game/Sealed", OBJECT, List.of(), writer -> writer.visitPermittedSubclass("mod/Permitted"));
		world.type("mod/Fine", "game/Base", "game/Face");
		world.type("mod/Orphan", "gone/Base", "gone/Face");
		world.type("mod/UnderFinal", "game/Final");
		world.type("mod/UnderHidden", "game/Hidden");
		world.type("mod/Swapped", "game/Face", "game/Base");
		world.type("mod/Permitted", "game/Sealed");
		world.type("mod/Uninvited", "game/Sealed");

		assertEquals(none(), world.problems("mod/Fine"));
		assertEquals(List.of("MISSING_SUPERTYPE gone/Base", "MISSING_SUPERTYPE gone/Face"), world.problems("mod/Orphan"));
		assertEquals("mod/Orphan", world.check("mod/Orphan").get(0).in());
		assertEquals(List.of("FINAL_SUPERTYPE game/Final"), world.problems("mod/UnderFinal"));
		assertEquals(List.of("NOT_ACCESSIBLE game/Hidden"), world.problems("mod/UnderHidden"));
		assertEquals(List.of("INCOMPATIBLE_CLASS game/Face", "INCOMPATIBLE_CLASS game/Base"), world.problems("mod/Swapped"));
		assertEquals(none(), world.problems("mod/Permitted"));
		assertEquals(List.of("FINAL_SUPERTYPE game/Sealed"), world.problems("mod/Uninvited"));

		world.tweaks.extendableClass("game/Sealed");
		assertEquals(none(), world.problems("mod/Uninvited"));
	}

	@Test
	void reportsAnOverriddenFinalMethod() {
		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> {
			empty(writer, PUBLIC | FINAL, "open", "()V");
			empty(writer, FINAL, "local", "()V");
			empty(writer, PRIVATE | FINAL, "hidden", "()V");
		});
		world.type("game/Middle", "game/Base");
		for (String name : List.of("mod/Child", "game/Child")) {
			world.add(PUBLIC, name, "game/Middle", List.of(), writer -> {
				for (String method : List.of("open", "local", "hidden")) empty(writer, PUBLIC, method, "()V");
			});
		}

		assertEquals(List.of("OVERRIDES_FINAL game/Base open()V"), world.problems("mod/Child"));
		assertEquals("mod/Child.open()V", world.check("mod/Child").get(0).in());
		assertEquals(List.of("OVERRIDES_FINAL game/Base open()V", "OVERRIDES_FINAL game/Base local()V"), world.problems("game/Child"));

		world.tweaks.extendableMethod("game/Base", "open", "()V");
		assertEquals(none(), world.problems("mod/Child"));
	}

	private void shapes() {
		world.add(INTERFACE | PUBLIC, "game/Face", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.add(PUBLIC | ABSTRACT, "game/Shape", OBJECT, List.of("game/Face"), writer -> method(writer, PUBLIC | ABSTRACT, "area", "()I"));
	}

	@Test
	void reportsAbstractMethodsAConcreteClassLeaves() {
		shapes();
		world.type("mod/Blank", "game/Shape");
		world.add(PUBLIC | ABSTRACT, "mod/StillAbstract", "game/Shape", List.of(), writer -> {
		});

		assertEquals(List.of("ABSTRACT_METHOD game/Shape area()I", "ABSTRACT_METHOD game/Face draw()V"), world.problems("mod/Blank"));
		assertEquals(none(), world.problems("mod/StillAbstract"));
	}

	@Test
	void acceptsImplementationsFromSuperclassesAndDefaultMethods() {
		shapes();
		world.add(PUBLIC | ABSTRACT, "mod/Half", "game/Shape", List.of(), writer -> empty(writer, PUBLIC, "area", "()I"));
		world.add(INTERFACE | PUBLIC, "mod/Drawing", OBJECT, List.of("game/Face"), writer -> empty(writer, PUBLIC, "draw", "()V"));
		world.type("mod/Whole", "mod/Half", "mod/Drawing");
		world.add(INTERFACE | PUBLIC, "mod/Undrawn", OBJECT, List.of("mod/Drawing"),
				writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.type("mod/Redone", "mod/Half", "mod/Undrawn");

		assertEquals(none(), world.problems("mod/Whole"));
		assertEquals(List.of("ABSTRACT_METHOD mod/Undrawn draw()V"), world.problems("mod/Redone"));
	}

	@Test
	void leavesAbstractMethodsAloneWhereTheyMayBeImplementedElsewhere() {
		shapes();
		world.type("mod/Broken", "game/Shape", "gone/Painter");
		world.type("mod/Mixed", "game/Shape");
		world.additions.put("mod/Mixed", List.of("area()I", "draw()V"));

		assertEquals(List.of("MISSING_SUPERTYPE gone/Painter"), world.problems("mod/Broken"));
		assertEquals(none(), world.problems("mod/Mixed"));
	}

	@Test
	void reportsASuperCallToAMethodThatIsNowAbstract() {
		shapes();
		world.add(PUBLIC, "mod/Use", "game/Shape", List.of(), writer -> {
			empty(writer, PUBLIC, "draw", "()V");
			method(writer, PUBLIC, "area", "()I", code -> {
				code.visitVarInsn(ALOAD, 0);
				call(code, INVOKESPECIAL, "game/Shape", "area", "()I");
				code.visitInsn(Opcodes.IRETURN);
			});
		});

		assertEquals(List.of("ABSTRACT_METHOD game/Shape area()I"), world.problems());
	}

	static Handle lambdaFactory(String name) {
		String parameters = "Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;";
		String rest = name.equals("metafactory")
				? "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;"
				: "[Ljava/lang/Object;";
		return new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", name,
				"(" + parameters + rest + ")Ljava/lang/invoke/CallSite;", false);
	}

	@Test
	void reportsALambdaForAnInterfaceMethodThatIsNotThere() {
		world.add(INTERFACE | PUBLIC, "game/Ticker", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "tick", "(I)V"));
		world.add(INTERFACE | PUBLIC, "game/Marker", OBJECT, List.of(), writer -> {
		});
		world.add(PUBLIC, "mod/Use", OBJECT, List.of(), writer -> {
			empty(writer, PUBLIC | STATIC, "body", "(I)V");
			method(writer, PUBLIC | STATIC, "run", "()V", code -> {
				Type type = Type.getMethodType("(I)V");
				Handle body = new Handle(Opcodes.H_INVOKESTATIC, "mod/Use", "body", "(I)V", false);
				code.visitInvokeDynamicInsn("tick", "()Lgame/Ticker;", lambdaFactory("metafactory"), type, body, type);
				code.visitInvokeDynamicInsn("onTick", "()Lgame/Ticker;", lambdaFactory("metafactory"), type, body, type);
				code.visitInvokeDynamicInsn("onTick", "()Lgame/Ticker;", lambdaFactory("altMetafactory"), type, body, type, 6, 1,
						Type.getObjectType("game/Marker"), 1, Type.getMethodType("(J)V"));
				code.visitInsn(Opcodes.RETURN);
			});
		});

		assertEquals(List.of("ABSTRACT_METHOD game/Ticker tick(I)V"), world.problems());
	}

	@Test
	void checksWhatDynamicSitesAndConstantsRefer() {
		world.type("mod/Boot");
		world.use(code -> {
			ConstantDynamic inner = new ConstantDynamic("inner", "Lgone/Inner;", BOOTSTRAP, Type.getObjectType("gone/Argument"));
			code.visitInvokeDynamicInsn("go", "()Lgone/Made;", BOOTSTRAP,
					new Handle(Opcodes.H_NEWINVOKESPECIAL, "gone/Built", "<init>", "()V", false));
			code.visitLdcInsn(new ConstantDynamic("outer", "I", BOOTSTRAP, inner));
		});

		assertEquals(List.of("MISSING_CLASS gone/Made", "MISSING_METHOD mod/Boot boot()V", "MISSING_CLASS gone/Built",
				"MISSING_CLASS gone/Inner", "MISSING_CLASS gone/Argument"), world.problems());
	}

	@Test
	void terminatesOnCircularHierarchies() {
		world.type("mod/A", "mod/B");
		world.type("mod/B", "mod/A");
		world.add(INTERFACE | PUBLIC, "mod/I", OBJECT, List.of("mod/J"), writer -> method(writer, PUBLIC | ABSTRACT, "go", "()V"));
		world.add(INTERFACE | PUBLIC, "mod/J", OBJECT, List.of("mod/I"), writer -> method(writer, PUBLIC | ABSTRACT, "go", "()V"));
		world.use("mod/Use", "mod/A", code -> {
			call(code, INVOKEVIRTUAL, "mod/A", "go", "()V");
			code.visitFieldInsn(GETSTATIC, "mod/I", "x", "I");
			call(code, INVOKEINTERFACE, "mod/I", "go", "()V");
		});
		world.type("mod/Both", OBJECT, "mod/I");

		assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
			assertEquals(List.of("MISSING_METHOD mod/A go()V", "MISSING_FIELD mod/I x:I"), world.problems());
			assertEquals(1, world.problems("mod/Both").size());
		});
	}

	@Test
	void stopsFollowingAHierarchyNoRealCodeHasAndSaysNothingOfTheRest() {
		world.add(PUBLIC, "mod/D0", OBJECT, List.of(), writer -> empty(writer, PUBLIC | STATIC, "top", "()V"));
		for (int i = 1; i <= 3000; i++) world.type("mod/D" + i, "mod/D" + (i - 1));
		world.use(code -> {
			call(code, INVOKESTATIC, "mod/D3000", "top", "()V");
			call(code, INVOKESTATIC, "mod/D3000", "none", "()V");
			call(code, INVOKESTATIC, "mod/D900", "none", "()V");
		});

		assertEquals(List.of("MISSING_METHOD mod/D900 none()V"), world.problems());
	}

	/** What isn't followed may implement the method, or be the class that opens its member to those below. */
	@Test
	void whatIsNotFollowedMayBeWhatFits() {
		String[] many = IntStream.range(0, 1100).mapToObj(i -> "mod/I" + i).toArray(String[]::new);
		for (String name : many) world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.type("mod/Wide", OBJECT, many);
		assertEquals(none(), world.problems("mod/Wide"));

		world.add(PUBLIC, "game/Base", OBJECT, List.of(), writer -> empty(writer, World.PROTECTED | STATIC, "guarded", "()V"));
		world.type("mod/D0", "game/Base");
		for (int i = 1; i <= 1100; i++) world.type("mod/D" + i, "mod/D" + (i - 1));
		for (String above : List.of("mod/D1100", "game/Base", OBJECT)) {
			world.use("mod/Use", above, code -> call(code, INVOKESTATIC, "game/Base", "guarded", "()V"));
			assertEquals(above.equals(OBJECT) ? List.of("NOT_ACCESSIBLE game/Base guarded()V") : none(), world.problems(), above);
		}
	}

	/** What is asked for is what a mod's result depends on, there or not, so another mod could make it depend on any number. */
	@Test
	void stopsAskingForMissingInterfacesNoRealCodeHas() {
		String[] missing = IntStream.range(0, 5000).mapToObj(i -> "gone/I" + i).toArray(String[]::new);
		world.type("mod/Wide", OBJECT, missing);
		world.use(code -> {
			code.visitFieldInsn(GETSTATIC, "mod/Wide", "gone", "I");
			code.visitInsn(Opcodes.POP);
			call(code, INVOKESTATIC, "mod/Wide", "gone", "()V");
		});
		Set<String> asked = ConcurrentHashMap.newKeySet();
		ClassIndex index = world.index().view(Map.of(), asked::add);
		assertEquals(1, new LinkChecker(index).check(world.node("mod/Use")).size());
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveField("mod/Wide", "gone:I"));
		assertTrue(asked.size() < 1100, asked.size() + " asked for");
	}

	@Test
	void stopsAskingForSuperclassesNoRealCodeHas() {
		ClassIndex index = new ClassIndex(name -> {
			if (!name.startsWith("deep/D")) return null;
			world.type(name, "deep/D" + (Integer.parseInt(name.substring("deep/D".length())) + 1));
			return world.classes.remove(name);
		});
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveField("deep/D0", "gone:I"));
	}

	@Test
	void refusesAReferenceWithoutAName() {
		world.use(code -> {
		});
		ClassNode node = world.node("mod/Use");
		node.methods.get(0).instructions.insert(new MethodInsnNode(INVOKESTATIC, null, null, null, false));
		LinkChecker checker = new LinkChecker(world.index());

		assertThrows(IllegalArgumentException.class, () -> checker.check(node));
	}

	@Test
	void readsBrokenDescriptorsToTheirEnd() {
		assertEquals(List.of("a/B"), Descriptors.classes("(La/B;L)V"));
		assertEquals(List.of(), Descriptors.classes("(L"));
		assertEquals("a/B", Descriptors.elementClass("[[La/B;"));
		assertEquals(null, Descriptors.elementClass("[[["));
		assertEquals(null, Descriptors.elementClass(""));
	}

	@Test
	void refusesAClassTheWorldCannotRead() {
		world.type("mod/Use");
		LinkChecker checker = new LinkChecker(new World().index());

		assertThrows(IllegalArgumentException.class, () -> checker.check(world.node("mod/Use")));
	}

	@Test
	void passesOverModuleDescriptors() {
		world.add(Opcodes.ACC_MODULE, "module-info", null, List.of(), writer -> {
		});

		assertEquals(none(), world.problems("module-info"));
	}

	@Test
	void reportsEachProblemOnceAndDescribesIt() {
		world.type("game/Holder");
		world.use(code -> {
			call(code, INVOKESTATIC, "game/Holder", "go", "()V");
			call(code, INVOKESTATIC, "game/Holder", "go", "()V");
			code.visitTypeInsn(NEW, "gone/Thing");
		});

		List<LinkProblem> problems = world.check("mod/Use");
		assertEquals(List.of("mod/Use.run()V: NoSuchMethodError: there is no method game/Holder.go()V",
				"mod/Use.run()V: NoClassDefFoundError: there is no class gone/Thing"), problems.stream().map(LinkProblem::describe).toList());
		assertEquals("mod/Use", problems.get(0).referencingClass());
	}

	/** With or without the mixin the member isn't there. */
	@Test
	void aMissingInterfaceThatAMixinGivesDoesNotExcuseAMissingMember() {
		world.type("game/Item");
		world.additions.put("game/Item", List.of("gone/Glows"));
		world.use(code -> {
			call(code, INVOKESTATIC, "game/Item", "none", "()V");
			code.visitFieldInsn(GETSTATIC, "game/Item", "none", "I");
		});

		assertEquals(List.of("MISSING_METHOD game/Item none()V", "MISSING_FIELD game/Item none:I"), world.problems());
		assertEquals(ClassIndex.Resolution.UNKNOWN, world.index().resolveMethod("game/Item", "none()V"), "whoever has it may be there another time");
	}

	/** The JVM looks through a class's interfaces before its superclass. */
	@Test
	void aConstantThatAMixinGivesIsNearerThanASuperclassesField() {
		world.add(INTERFACE | PUBLIC, "compat/Logging", OBJECT, List.of(), writer -> field(writer, PUBLIC | STATIC | FINAL, "LOG", "I"));
		world.type("game/Mob", "game/Entity");
		world.additions.put("game/Mob", List.of("compat/Logging"));
		for (int access : new int[] {PRIVATE | STATIC, World.PROTECTED, PUBLIC}) {
			world.add(PUBLIC, "game/Entity", OBJECT, List.of(), writer -> field(writer, access, "LOG", "I"));
			world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Mob", "LOG", "I"));
			assertEquals(none(), world.problems(), "access " + access);
			world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Entity", "LOG", "I"));
			assertEquals(1, world.problems().size(), "access " + access);
		}
		world.add(PUBLIC, "game/Mob", "game/Entity", List.of(), writer -> field(writer, PRIVATE | STATIC, "LOG", "I"));
		world.use(code -> code.visitFieldInsn(GETSTATIC, "game/Mob", "LOG", "I"));
		assertEquals(List.of("NOT_ACCESSIBLE game/Mob LOG:I"), world.problems());
	}

	/** The mod whose mixin adds the interface answers for that, not every one that has a class below. */
	@Test
	void whatAnAddedInterfaceLeavesOpenIsNoProblemOfTheClassesBelow() {
		world.type("game/Block").type("mod/Use", "game/Block");
		world.add(INTERFACE | PUBLIC, "compat/Glows", OBJECT, List.of("compat/Above"), writer -> method(writer, PUBLIC | ABSTRACT, "glow", "()V"));
		world.add(INTERFACE | PUBLIC, "compat/Above", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "rise", "()V"));
		world.additions.put("game/Block", List.of("compat/Glows"));

		assertEquals(none(), world.problems());
	}

	/** Every mod that uses the class would depend on them, and on all that they extend. */
	@Test
	void whatMixinsGiveIsLookedAtOnlyWhereSomethingIsMissing() {
		List<String> given = IntStream.range(0, 20).mapToObj(i -> "evil/I" + i).toList();
		given.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, IntStream.range(0, 50).mapToObj(i -> name + "/" + i + "x".repeat(200)).toList(), writer -> {
		}));
		world.add(PUBLIC, "game/Block", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "there", "()V"));
		world.type("mod/Below", "game/Block");
		world.additions.put("game/Block", given);
		Set<String> asked = ConcurrentHashMap.newKeySet();
		ClassIndex index = world.index().view(Map.of(), asked::add);
		world.use("mod/Use", "game/Block", code -> call(code, INVOKEVIRTUAL, "mod/Below", "there", "()V"));
		assertEquals(List.of(), new LinkChecker(index).check(world.node("mod/Use")));
		assertEquals(Set.of("mod/Use", "mod/Below", "game/Block", OBJECT), asked);

		world.use("mod/Other", "game/Block", code -> call(code, INVOKEVIRTUAL, "mod/Below", "gone", "()V"));
		assertEquals(List.of(), new LinkChecker(index).check(world.node("mod/Other")), "nobody knows what the rest have");
		assertEquals(ClassIndex.Resolution.UNKNOWN, index.resolveMethod("mod/Below", "gone()V"));
		assertTrue(asked.stream().mapToInt(String::length).sum() < 20_000, asked.size() + " asked for");
	}

	/** The interface has the code of a method that another, which the class has itself, only declares. */
	@Test
	void whatAMixinGivesMayImplementWhatTheClassHasToHave() {
		world.add(INTERFACE | PUBLIC, "game/Shape", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "draw", "()V"));
		world.add(PUBLIC | ABSTRACT, "game/Base", OBJECT, List.of("game/Shape"), writer -> {
		});
		world.add(INTERFACE | PUBLIC, "compat/Round", OBJECT, List.of("game/Shape"), writer -> empty(writer, PUBLIC, "draw", "()V"));
		world.add(PUBLIC, "mod/Use", "game/Base", List.of(), writer -> method(writer, PUBLIC, "run", "()V", code -> {
			code.visitVarInsn(Opcodes.ALOAD, 0);
			call(code, INVOKESPECIAL, "game/Base", "draw", "()V");
			code.visitInsn(Opcodes.RETURN);
		}));
		assertEquals(List.of("ABSTRACT_METHOD game/Shape draw()V", "ABSTRACT_METHOD game/Shape draw()V"), world.problems());
		world.additions.put("game/Base", List.of("compat/Round"));
		assertEquals(none(), world.problems());

		List<String> many = IntStream.range(0, 300).mapToObj(i -> "evil/I" + i).toList();
		many.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.additions.put("game/Base", many.subList(0, 200));
		assertEquals(2, world.problems().size());
		world.additions.put("game/Base", many);
		assertEquals(none(), world.problems(), "one that isn't looked at may have the code");
	}

	private static void fill(ClassWriter writer) {
		for (int i = 0; i < 20; i++) writer.visitField(PUBLIC | STATIC | FINAL, "text" + i, "Ljava/lang/String;", null, i + "x".repeat(60_000)).visitEnd();
	}

	/** Its file is too large to look into, not absent, and nothing is known of what it has. */
	@Test
	void aClassTooLargeToLookIntoIsThere() {
		world.add(PUBLIC | ABSTRACT, "mod/Large", "game/Base", List.of(), writer -> {
			empty(writer, PUBLIC | STATIC, "own", "()V");
			fill(writer);
		});
		world.add(PUBLIC | ABSTRACT, "game/Base", OBJECT, List.of(), writer -> {
			method(writer, PUBLIC | ABSTRACT, "draw", "()V");
			empty(writer, World.PRIVATE | STATIC, "own", "()V");
			field(writer, World.PRIVATE | STATIC, "text1", "Ljava/lang/String;");
		});
		world.use("mod/Use", "mod/Large", code -> {
			call(code, INVOKESTATIC, "mod/Large", "own", "()V");
			call(code, INVOKESTATIC, "mod/Large", "other", "()V");
			code.visitFieldInsn(GETSTATIC, "mod/Large", "text1", "Ljava/lang/String;");
			code.visitTypeInsn(Opcodes.NEW, "mod/Large");
			code.visitInsn(Opcodes.DUP);
			call(code, INVOKESPECIAL, "mod/Large", "<init>", "(I)V");
		});
		assertEquals(List.of("INCOMPATIBLE_CLASS mod/Large"), world.problems());
		assertEquals(ClassIndex.Resolution.UNKNOWN, world.index().resolveMethod("mod/Use", "gone()V"));
	}

	/** It may have the code of a method that one above it only declares, or a static one of the same name. */
	@Test
	void anInterfaceTooLargeToLookIntoMayHaveTheMethod() {
		world.add(INTERFACE | PUBLIC, "lib/Task", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "run", "()V"));
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of("lib/Task"), writer -> {
			empty(writer, PUBLIC, "run", "()V");
			fill(writer);
		});
		world.type("lib/Base", OBJECT, "lib/Large");
		world.add(PUBLIC, "mod/Use", "lib/Base", List.of(), writer -> method(writer, PUBLIC, "run", "()V", code -> {
			code.visitVarInsn(Opcodes.ALOAD, 0);
			call(code, INVOKESPECIAL, "lib/Base", "run", "()V");
			code.visitMethodInsn(INVOKESTATIC, "lib/Large", "run", "()V", true);
			code.visitInsn(Opcodes.RETURN);
		}));
		assertEquals(none(), world.problems());
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of("lib/Task"), writer -> {
		});
		assertEquals(List.of("ABSTRACT_METHOD lib/Task run()V", "INCOMPATIBLE_CLASS lib/Task run()V"), world.problems());
	}

	/** Java's compiler refuses such a name, the JVM doesn't. */
	@Test
	void anInterfaceTooLargeToLookIntoMayHaveAStaticMethodNamedAsOneOfObject() {
		world.add(INTERFACE | PUBLIC, "lib/Large", OBJECT, List.of(), writer -> {
			empty(writer, PUBLIC | STATIC, "notify", "()V");
			fill(writer);
		});
		world.use(code -> code.visitMethodInsn(INVOKESTATIC, "lib/Large", "notify", "()V", true));
		assertEquals(none(), world.problems());
	}

	@Test
	void aNestHostTooLargeToLookIntoMayListTheClass() {
		nest(true);
		world.add(PUBLIC, "mod/Outer", OBJECT, List.of(), writer -> {
			field(writer, PRIVATE, "secret", "I");
			fill(writer);
		});
		assertEquals(none(), world.problems("mod/Outer$Other"));
	}

	/** Each result that depends on them keeps their names. */
	@Test
	void interfacesWithNamesNoRealOnesHaveMakeNothingMissing() {
		List<String> given = IntStream.range(0, 100).mapToObj(i -> "evil/" + "x".repeat(300) + i).toList();
		given.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.type("game/Block");
		world.use(code -> call(code, INVOKEVIRTUAL, "game/Block", "maybe", "()V"));
		world.additions.put("game/Block", given.subList(0, 40));
		assertEquals(List.of("MISSING_METHOD game/Block maybe()V"), world.problems());
		world.additions.put("game/Block", given);
		assertEquals(none(), world.problems());
	}

	/** Past the limit nobody knows what is there, so nothing is said of it. */
	@Test
	void moreInterfacesThanAreFollowedMakeNothingMissing() {
		List<String> many = IntStream.range(0, 1100).mapToObj(i -> "evil/I" + i).toList();
		many.forEach(name -> world.add(INTERFACE | PUBLIC, name, OBJECT, List.of(), writer -> {
		}));
		world.add(INTERFACE | PUBLIC, "game/Feature", OBJECT, List.of(), writer -> empty(writer, PUBLIC, "enable", "()V"));
		world.type("game/Base", OBJECT, "game/Feature").type("game/Block", "game/Base");
		world.additions.put("game/Block", many);
		world.use(code -> {
			call(code, INVOKEVIRTUAL, "game/Block", "enable", "()V");
			call(code, INVOKEVIRTUAL, "game/Block", "maybe", "()V");
			code.visitFieldInsn(GETSTATIC, "game/Block", "maybe", "I");
		});
		assertEquals(none(), world.problems());

		world.type("game/Block", "game/Base", many.toArray(String[]::new));
		world.additions.clear();
		assertEquals(none(), world.problems());
	}
}
