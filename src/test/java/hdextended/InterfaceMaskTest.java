package hdextended;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;
import static org.junit.Assert.*;

public class InterfaceMaskTest {
	@Test public void keepsOnlyOccupancyAndNormalizedPlacement() {
		int[] pixels = new int[257 * 161];
		pixels[0] = 0x00ffffff;
		pixels[65] = 0x80010203;
		pixels[pixels.length - 1] = 0xffbbaacc;
		byte[] mask = InterfaceMask.encode(pixels, 257, 161, 50, 20, 300, 160, 400, 200);
		assertEquals(1292, mask.length);
		var header = ByteBuffer.wrap(mask).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(2, header.getInt());
		assertEquals(8192, header.getShort() & 65535);
		assertEquals(6554, header.getShort() & 65535);
		assertEquals(57343, header.getShort() & 65535);
		assertEquals(58982, header.getShort() & 65535);
		for (int i = 12; i < mask.length; i++)
			assertEquals(i == 16 ? 1 : i == 1291 ? 128 : 0, mask[i] & 255);
		pixels[65] = 0xffff00ff;
		assertArrayEquals(mask, InterfaceMask.encode(pixels, 257, 161, 100, 40, 600, 320, 800, 400));
	}

	@Test public void ignoresIncompleteFrames() {
		assertNull(InterfaceMask.encode(new int[7], 4, 2, 0, 0, 4, 2, 4, 2));
		assertNull(InterfaceMask.encode(new int[8], 4, 2, 0, 0, 4, 2, 3, 2));
	}
}
