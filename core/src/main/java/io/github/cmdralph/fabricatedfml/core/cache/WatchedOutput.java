package io.github.cmdralph.fabricatedfml.core.cache;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Tells a failure to write from one of whatever hands over what is written. */
final class WatchedOutput extends FilterOutputStream {
	private boolean failed;

	WatchedOutput(OutputStream out) {
		super(out);
	}

	boolean failed() {
		return failed;
	}

	@Override
	public void write(int b) throws IOException {
		try {
			out.write(b);
		} catch (IOException e) {
			failed = true;
			throw e;
		}
	}

	@Override
	public void write(byte[] b, int off, int len) throws IOException {
		try {
			out.write(b, off, len);
		} catch (IOException e) {
			failed = true;
			throw e;
		}
	}

	@Override
	public void close() throws IOException {
		try {
			super.close();
		} catch (IOException e) {
			failed = true;
			throw e;
		}
	}
}
