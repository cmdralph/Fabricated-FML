package io.github.cmdralph.fabricatedfml.tools.names;

import java.io.IOException;

/** No table that is right can be made of these inputs. */
final class TableException extends IOException {
	TableException(String message) {
		super(message);
	}

	TableException(String message, Throwable cause) {
		super(message, cause);
	}
}
