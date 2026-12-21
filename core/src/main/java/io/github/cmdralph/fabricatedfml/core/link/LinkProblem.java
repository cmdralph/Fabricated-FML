package io.github.cmdralph.fabricatedfml.core.link;

/**
 * A reference in a class that the Java virtual machine would refuse.
 *
 * @param in     where it is: {@code pkg/Cls} for the class itself or {@code pkg/Cls.name(desc)ret} for a method
 * @param owner  the class at fault, by internal name. For a missing member it is the class the code names; for a member
 *               that may not be used as it is, the class that declares it
 * @param member {@code null} for a problem with the class, {@code name(desc)ret} for a method, {@code name:desc} for a field
 */
public record LinkProblem(Kind kind, String in, String owner, String member) {
	public enum Kind {
		MISSING_CLASS("NoClassDefFoundError", "there is no class"),
		MISSING_METHOD("NoSuchMethodError", "there is no method"),
		MISSING_FIELD("NoSuchFieldError", "there is no field"),
		NOT_ACCESSIBLE("IllegalAccessError", "no access to"),
		/** Static against instance, class against interface, or creating what cannot be created. */
		INCOMPATIBLE_CLASS("IncompatibleClassChangeError", "not the kind of thing the code expects:"),
		MISSING_SUPERTYPE("NoClassDefFoundError", "there is no superclass or superinterface"),
		/** The superclass is final, or the supertype is sealed and does not permit this class. */
		FINAL_SUPERTYPE("IncompatibleClassChangeError", "final or sealed against this class:"),
		OVERRIDES_FINAL("VerifyError", "overrides the final method"),
		ABSTRACT_METHOD("AbstractMethodError", "nothing implements");

		private final String error;
		private final String text;

		Kind(String error, String text) {
			this.error = error;
			this.text = text;
		}

		/** The simple name of the error the virtual machine throws. */
		public String error() {
			return error;
		}
	}

	/** The class {@link #in} is in. */
	public String referencingClass() {
		int dot = in.indexOf('.');
		return dot < 0 ? in : in.substring(0, dot);
	}

	public String describe() {
		return in + ": " + kind.error + ": " + kind.text + " " + (member == null ? owner : owner + "." + member);
	}
}
