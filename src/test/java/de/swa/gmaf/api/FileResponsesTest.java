package de.swa.gmaf.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

class FileResponsesTest {

	@TempDir
	File dir;
	File file;
	byte[] content = new byte[20000]; // larger than the 8 KiB copy buffer

	@BeforeEach
	void createFile() throws Exception {
		for (int i = 0; i < content.length; i++) content[i] = (byte) (i * 31);
		file = new File(dir, "clip.mp4");
		Files.write(file.toPath(), content);
	}

	private static byte[] body(Response r) throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		((StreamingOutput) r.getEntity()).write(out);
		return out.toByteArray();
	}

	@Test
	void withoutRangeSendsTheWholeFileAndAdvertisesRanges() throws Exception {
		Response r = FileResponses.serve(file, "video/mp4", null).build();
		assertEquals(200, r.getStatus());
		assertEquals("bytes", r.getHeaderString("Accept-Ranges"));
		assertEquals("20000", r.getHeaderString("Content-Length"));
		assertArrayEquals(content, body(r));
	}

	@Test
	void sendsTheRequestedRangeAs206() throws Exception {
		Response r = FileResponses.serve(file, "video/mp4", "bytes=10000-10099").build();
		assertEquals(206, r.getStatus());
		assertEquals("bytes 10000-10099/20000", r.getHeaderString("Content-Range"));
		assertEquals("100", r.getHeaderString("Content-Length"));
		assertArrayEquals(Arrays.copyOfRange(content, 10000, 10100), body(r));
	}

	@Test
	void openEndedRangeRunsToTheEnd() throws Exception {
		Response r = FileResponses.serve(file, "video/mp4", "bytes=5-").build();
		assertEquals(206, r.getStatus());
		assertEquals("bytes 5-19999/20000", r.getHeaderString("Content-Range"));
		assertArrayEquals(Arrays.copyOfRange(content, 5, 20000), body(r));
	}

	@Test
	void suffixRangeSendsTheLastBytes() throws Exception {
		Response r = FileResponses.serve(file, "video/mp4", "bytes=-500").build();
		assertEquals(206, r.getStatus());
		assertEquals("bytes 19500-19999/20000", r.getHeaderString("Content-Range"));
		assertArrayEquals(Arrays.copyOfRange(content, 19500, 20000), body(r));
	}

	@Test
	void rangePastTheEndIsClampedOrRejected() {
		assertEquals("bytes 19990-19999/20000",
				FileResponses.serve(file, "video/mp4", "bytes=19990-99999").build().getHeaderString("Content-Range"));
		Response r = FileResponses.serve(file, "video/mp4", "bytes=20000-").build();
		assertEquals(416, r.getStatus());
		assertEquals("bytes */20000", r.getHeaderString("Content-Range"));
	}

	@Test
	void malformedOrMultipleRangesFallBackToTheWholeFile() {
		for (String h : new String[] { "bytes=abc", "items=0-1", "bytes=5-2", "bytes=0-1,5-6", "bytes=-",
				"bytes=99999999999999999999-" }) {
			assertNull(FileResponses.parseRange(h, 20000), h);
			assertEquals(200, FileResponses.serve(file, "video/mp4", h).build().getStatus(), h);
		}
	}
}
