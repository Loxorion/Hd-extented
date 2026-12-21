package hdextended;

import java.awt.Canvas;
import java.awt.Component;
import java.awt.Window;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** One flag per block of the RuneLite interface. No color, labels or account information. */
final class InterfaceMask {
	static final int COLS = 128, ROWS = 80, HEADER = 12;
	static final int LENGTH = HEADER + COLS * ROWS / 8;

	private InterfaceMask() {}

	static byte[] capture(Canvas canvas, int[] pixels, int width, int height) {
		if (canvas == null || !canvas.isShowing()) return null;
		int x = 0, y = 0;
		Component frame = canvas;
		while (frame != null && !(frame instanceof Window)) {
			x += frame.getX();
			y += frame.getY();
			frame = frame.getParent();
		}
		if (frame == null) return null;
		return encode(pixels, width, height, x, y, canvas.getWidth(), canvas.getHeight(),
			frame.getWidth(), frame.getHeight());
	}

	private static short fraction(int value, int size) {
		return (short) Math.round(65535.0 * value / size);
	}

	static byte[] encode(int[] pixels, int width, int height, int x, int y, int w, int h, int outerW, int outerH) {
		if (pixels == null || width <= 0 || height <= 0 || (long) width * height > pixels.length ||
			x < 0 || y < 0 || w <= 0 || h <= 0 || (long) x + w > outerW || (long) y + h > outerH) return null;
		byte[] data = new byte[LENGTH];
		var packet = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		packet.putInt(2).putShort(fraction(x, outerW)).putShort(fraction(y, outerH))
			.putShort(fraction(x + w, outerW)).putShort(fraction(y + h, outerH));
		// Use the real pre-composition alpha, including overlays and transparent chat.
		// Stop at the first visible pixel of each block. Never retain the source.
		for (int row = 0; row < ROWS; row++) {
			int y0 = row * height / ROWS, y1 = (row + 1) * height / ROWS;
			for (int col = 0; col < COLS; col++) {
				int x0 = col * width / COLS, x1 = (col + 1) * width / COLS;
				for (int line = y0; line < y1; line++) {
					int end = line * width + x1;
					int k = line * width + x0;
					int combined = 0;
					for (; k + 7 < end; k += 8)
						combined |= pixels[k] | pixels[k+1] | pixels[k+2] | pixels[k+3]
							| pixels[k+4] | pixels[k+5] | pixels[k+6] | pixels[k+7];
					for (; k < end; k++) combined |= pixels[k];
					if ((combined >>> 24) < 16) continue;
					int bit = row * COLS + col;
					data[HEADER + (bit >>> 3)] |= 1 << (bit & 7);
					break;
				}
			}
		}
		return data;
	}
}
