package de.swa.gmaf.api;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Serves a file with support for single HTTP byte ranges (RFC 9110, section 14).
 * Browsers need range responses to seek in audio and video: without them a seek
 * restarts the media from the beginning.
 */
final class FileResponses {

	private static final Pattern SINGLE_RANGE = Pattern.compile("^bytes=(\\d*)-(\\d*)$");

	private FileResponses() {
	}

	/**
	 * @param file  existing file to send
	 * @param type  media type of the response
	 * @param range value of the Range request header, may be null
	 * @return 206 with the requested bytes, 416 if the range starts past the end,
	 *         or 200 with the whole file when there is no (usable) range
	 */
	static Response.ResponseBuilder serve(File file, String type, String range) {
		long length = file.length();
		long[] r = parseRange(range, length);
		if (r == null) {
			return Response.ok(stream(file, 0, length))
					.type(type)
					.header("Accept-Ranges", "bytes")
					.header("Content-Length", length);
		}
		if (r.length == 0) {
			return Response.status(Response.Status.REQUESTED_RANGE_NOT_SATISFIABLE)
					.header("Accept-Ranges", "bytes")
					.header("Content-Range", "bytes */" + length);
		}
		long start = r[0], end = r[1];
		return Response.status(Response.Status.PARTIAL_CONTENT)
				.entity(stream(file, start, end - start + 1))
				.type(type)
				.header("Accept-Ranges", "bytes")
				.header("Content-Range", "bytes " + start + "-" + end + "/" + length)
				.header("Content-Length", end - start + 1);
	}

	/**
	 * @return null to send the whole file (no header, malformed, or several ranges),
	 *         an empty array if the range cannot be satisfied, else {first, last} byte
	 */
	static long[] parseRange(String header, long length) {
		if (header == null) return null;
		Matcher m = SINGLE_RANGE.matcher(header.trim());
		if (!m.matches()) return null;
		String first = m.group(1), last = m.group(2);
		try {
			if (first.isEmpty()) {
				// suffix range "bytes=-N": the last N bytes
				if (last.isEmpty()) return null;
				long n = Long.parseLong(last);
				if (n == 0 || length == 0) return new long[0];
				return new long[] { Math.max(0, length - n), length - 1 };
			}
			long start = Long.parseLong(first);
			long end = last.isEmpty() ? Long.MAX_VALUE : Long.parseLong(last);
			if (end < start) return null;
			if (start >= length) return new long[0];
			return new long[] { start, Math.min(end, length - 1) };
		} catch (NumberFormatException tooLarge) {
			return null;
		}
	}

	private static StreamingOutput stream(File file, long offset, long count) {
		return output -> {
			try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
				in.seek(offset);
				byte[] buffer = new byte[8192];
				long remaining = count;
				while (remaining > 0) {
					int read = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
					if (read == -1) break;
					output.write(buffer, 0, read);
					remaining -= read;
				}
				output.flush();
			} catch (IOException e) {
				System.err.println("Client disconnected while sending " + file.getName() + ": " + e.getMessage());
				throw e;
			}
		};
	}
}
