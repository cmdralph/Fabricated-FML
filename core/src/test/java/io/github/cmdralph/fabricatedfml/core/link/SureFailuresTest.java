package io.github.cmdralph.fabricatedfml.core.link;

import static io.github.cmdralph.fabricatedfml.core.link.World.ABSTRACT;
import static io.github.cmdralph.fabricatedfml.core.link.World.FINAL;
import static io.github.cmdralph.fabricatedfml.core.link.World.INTERFACE;
import static io.github.cmdralph.fabricatedfml.core.link.World.OBJECT;
import static io.github.cmdralph.fabricatedfml.core.link.World.PUBLIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.STATIC;
import static io.github.cmdralph.fabricatedfml.core.link.World.empty;
import static io.github.cmdralph.fabricatedfml.core.link.World.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.objectweb.asm.Opcodes.ATHROW;
import static org.objectweb.asm.Opcodes.GOTO;
import static org.objectweb.asm.Opcodes.ICONST_0;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.RETURN;

import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

class SureFailuresTest {
	private final World world = new World();
	private boolean constructed = true;

	private static void need(MethodVisitor code, String type) {
		code.visitTypeInsn(NEW, "gone/" + type);
	}

	/** The classes a constructor holding this code surely misses. */
	private List<String> sure(Consumer<MethodVisitor> body) {
		world.add(PUBLIC, "mod/Entry", OBJECT, List.of(), writer -> method(writer, PUBLIC, "<init>", "()V", code -> {
			body.accept(code);
			code.visitInsn(RETURN);
		}));
		return sure();
	}

	private List<String> sure() {
		return SureFailures.of(world.node("mod/Entry"), world.check("mod/Entry"), world.index(), constructed).stream()
				.map(problem -> problem.owner().replace("gone/", "") + (problem.member() == null ? "" : "." + problem.member()))
				.toList();
	}

	@Test
	void takesTheStraightLineOfTheInitialiserAndTheConstructor() {
		world.add(PUBLIC, "mod/Entry", OBJECT, List.of(), writer -> {
			method(writer, STATIC, "<clinit>", "()V", code -> {
				need(code, "Static");
				code.visitInsn(RETURN);
			});
			method(writer, PUBLIC, "<init>", "()V", code -> {
				need(code, "Built");
				code.visitInsn(RETURN);
				need(code, "Dead");
			});
			method(writer, PUBLIC, "later", "()V", code -> {
				need(code, "Later");
				code.visitInsn(RETURN);
			});
		});

		assertEquals(List.of("Static", "Built"), sure());
	}

	@Test
	void aClassThatIsOnlyLoadedNeedsNoWorkingConstructor() {
		world.add(PUBLIC, "mod/Entry", OBJECT, List.of(), writer -> {
			method(writer, STATIC, "<clinit>", "()V", code -> {
				need(code, "Static");
				code.visitInsn(RETURN);
			});
			method(writer, PUBLIC, "<init>", "()V", code -> {
				need(code, "Built");
				code.visitInsn(RETURN);
			});
		});
		constructed = false;
		assertEquals(List.of("Static"), sure());
	}

	@Test
	void stopsWhereTheCodeBranches() {
		assertEquals(List.of("Before"), sure(code -> {
			need(code, "Before");
			Label skip = new Label();
			code.visitInsn(ICONST_0);
			code.visitJumpInsn(IFEQ, skip);
			need(code, "Maybe");
			code.visitLabel(skip);
			need(code, "After");
		}));
	}

	@Test
	void stopsAtSwitchesThrowsAndLoops() {
		assertEquals(List.of(), sure(code -> {
			Label only = new Label();
			code.visitInsn(ICONST_0);
			code.visitTableSwitchInsn(0, 0, only, only);
			code.visitLabel(only);
			need(code, "After");
		}));
		assertEquals(List.of("Before"), sure(code -> {
			need(code, "Before");
			code.visitInsn(ATHROW);
			need(code, "After");
		}));
		assertEquals(List.of("Inside"), sure(code -> {
			Label loop = new Label();
			code.visitLabel(loop);
			need(code, "Inside");
			code.visitJumpInsn(GOTO, loop);
			need(code, "After");
		}));
	}

	@Test
	void followsAForwardGoto() {
		assertEquals(List.of("Target"), sure(code -> {
			Label target = new Label();
			code.visitJumpInsn(GOTO, target);
			need(code, "Skipped");
			code.visitLabel(target);
			need(code, "Target");
		}));
	}

	/** {@code try { new Guarded } catch (...) { new Handler; handler } new After}. */
	private List<String> guarded(Consumer<MethodVisitor> handler) {
		return sure(code -> {
			Label start = new Label();
			Label end = new Label();
			Label caught = new Label();
			Label after = new Label();
			code.visitTryCatchBlock(start, end, caught, "java/lang/Throwable");
			code.visitLabel(start);
			need(code, "Guarded");
			code.visitLabel(end);
			code.visitJumpInsn(GOTO, after);
			code.visitLabel(caught);
			need(code, "Handler");
			handler.accept(code);
			code.visitLabel(after);
			need(code, "After");
		});
	}

	@Test
	void ignoresWhatATryBlockCovers() {
		assertEquals(List.of("After"), guarded(code -> {
		}));
	}

	@Test
	void carriesOnPastAHandlerThatRethrows() {
		assertEquals(List.of("After"), guarded(code -> code.visitInsn(ATHROW)));
	}

	@Test
	void stopsAtATryBlockWhoseHandlerCanSkipTheRest() {
		assertEquals(List.of(), guarded(code -> code.visitInsn(RETURN)));
		assertEquals(List.of(), guarded(code -> {
			Label on = new Label();
			code.visitInsn(ICONST_0);
			code.visitJumpInsn(IFEQ, on);
			code.visitInsn(RETURN);
			code.visitLabel(on);
		}));
	}

	@Test
	void leavesOutCastsAndCallsThatOnlyFailWhenMade() {
		world.add(INTERFACE | PUBLIC, "game/Ticker", OBJECT, List.of(), writer -> method(writer, PUBLIC | ABSTRACT, "tick", "()V"));
		assertEquals(List.of("Linked"), sure(code -> {
			code.visitInsn(Opcodes.ACONST_NULL);
			code.visitTypeInsn(Opcodes.CHECKCAST, "gone/Cast");
			code.visitTypeInsn(Opcodes.INSTANCEOF, "gone/Tested");
			Handle factory = LinkCheckerTest.lambdaFactory("metafactory");
			code.visitInvokeDynamicInsn("renamed", "()Lgame/Ticker;", factory, Type.getMethodType("()V"));
			code.visitInvokeDynamicInsn("tick", "()Lgone/Linked;", factory, Type.getMethodType("()V"));
		}));
	}

	private void constructors(int second, Consumer<MethodVisitor> one, Consumer<MethodVisitor> other) {
		world.add(PUBLIC, "mod/Entry", OBJECT, List.of(), writer -> {
			method(writer, PUBLIC, "<init>", "()V", code -> {
				one.accept(code);
				code.visitInsn(RETURN);
			});
			method(writer, second, "<init>", "(I)V", code -> {
				other.accept(code);
				code.visitInsn(RETURN);
			});
		});
	}

	@Test
	void takesOnlyWhatEveryPublicConstructorMeets() {
		constructors(PUBLIC, code -> {
			need(code, "Both");
			need(code, "One");
		}, code -> need(code, "Both"));

		assertEquals(List.of("Both"), sure());
	}

	@Test
	void passesOverAConstructorTheLoaderCannotCall() {
		constructors(0, code -> need(code, "Open"), code -> need(code, "Closed"));

		assertEquals(List.of("Open"), sure());
	}

	@Test
	void reportsBrokenSupertypesHoweverFarUp() {
		world.add(INTERFACE | PUBLIC, "lib/Face", OBJECT, List.of("gone/Parent"), writer -> {
		});
		world.add(PUBLIC, "lib/Root", "gone/Base", List.of(), writer -> {
		});
		world.type("lib/Middle", "lib/Root", "lib/Face");
		world.type("mod/Entry", "lib/Middle");

		assertEquals(List.of("Base", "Parent"), sure());
	}

	@Test
	void reportsFinalMethodsOverriddenHoweverFarUpButNoAbstractOnes() {
		world.add(PUBLIC | ABSTRACT, "game/Base", OBJECT, List.of(), writer -> {
			empty(writer, PUBLIC | FINAL, "stop", "()V");
			method(writer, PUBLIC | ABSTRACT, "go", "()V");
		});
		world.add(PUBLIC, "lib/Middle", "game/Base", List.of(), writer -> empty(writer, PUBLIC, "stop", "()V"));
		world.type("mod/Entry", "lib/Middle");

		assertEquals(List.of("game/Base.stop()V"), sure());
	}

	@Test
	void takesOnlyTheProblemsItIsGiven() {
		world.add(PUBLIC, "mod/Entry", OBJECT, List.of(), writer -> method(writer, PUBLIC, "<init>", "()V", code -> {
			need(code, "Known");
			code.visitInsn(RETURN);
		}));

		assertEquals(List.of(), SureFailures.of(world.node("mod/Entry"), List.of(), world.index(), true));
	}

	/** What a mixin adds is for the mod that brings the mixin to answer for: its plugin may leave it out, and Mixin makes accessors public. */
	@Test
	void whatMixinsGiveASuperclassIsNotHeldAgainstTheClassBelow() {
		world.type("game/Item").type("mod/Entry", "game/Item");
		world.add(INTERFACE, "compat/ItemAccessor", OBJECT, List.of(), writer -> {
		});
		world.add(INTERFACE | PUBLIC, "compat/Wrapped", OBJECT, List.of("gone/Far"), writer -> {
		});
		world.type("compat/NoInterface");
		world.additions.put("game/Item", List.of("gone/Glows", "compat/ItemAccessor", "compat/Wrapped", "compat/NoInterface"));
		world.additions.put("mod/Entry", List.of("gone/More"));
		assertEquals(List.of(), sure());
		assertEquals(List.of(), world.problems("mod/Entry"));
	}

	@Test
	void anInterfaceTheClassHasItselfCountsEvenIfAMixinGivesItToo() {
		world.type("game/Item", OBJECT, "gone/Glows").type("mod/Entry", "game/Item");
		world.additions.put("game/Item", List.of("gone/Glows"));
		assertEquals(List.of("Glows"), sure());
	}
}
