package hdextended;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import javax.swing.Timer;
import net.runelite.api.Client;
import net.runelite.api.Point;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.client.plugins.fps.FpsOverlay;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.OverlayUtil;

/** EDT owns registration. The render thread only reads the last measured rate. */
final class OutputCounter extends Overlay {
	private final Client client;
	private final OverlayManager overlays;
	private final Timer expiry = new Timer(2200, e -> clear());
	private Overlay original;
	private volatile int fps;

	OutputCounter(Client client, OverlayManager overlays) {
		this.client = client;
		this.overlays = overlays;
		expiry.setRepeats(false);
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_WIDGETS);
		setPriority(PRIORITY_HIGH);
	}

	void start() {
		replaceNative();
		overlays.add(this);
	}

	void sample(String value) {
		int next;
		try {
			next = Integer.parseInt(value);
		} catch (NumberFormatException e) {
			next = 0;
		}
		if (next <= 0 || next > 10000) {
			clear();
			return;
		}
		fps = next;
		expiry.restart();
	}

	void nativeChanged(boolean enabled) {
		if (!enabled) original = null;
		else replaceNative();
	}

	private void replaceNative() {
		overlays.removeIf(overlay -> {
			if (!(overlay instanceof FpsOverlay)) return false;
			original = overlay;
			return true;
		});
	}

	void clear() {
		expiry.stop();
		fps = 0;
	}

	void close() {
		clear();
		overlays.remove(this);
		if (original != null) overlays.add(original);
		original = null;
	}

	@Override
	public Dimension render(Graphics2D graphics) {
		int rate = fps;
		if (rate <= 0) rate = client.getFPS();
		String text = rate + " FPS";
		var metrics = graphics.getFontMetrics();
		int right = client.getRealDimensions().width - 1;
		var logout = client.getWidget(InterfaceID.ToplevelPreEoc.ICON10);
		if (logout != null && !logout.isHidden()) right -= logout.getWidth();
		Point point = new Point(right - metrics.stringWidth(text), metrics.getAscent() - metrics.getDescent() + 1);
		OverlayUtil.renderTextLocation(graphics, point, text, Color.YELLOW);
		return null;
	}
}
