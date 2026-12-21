package hdextended;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;

/** DEV only. The child gets a private pipe and its parent's PID, no RuneLite account data. */
@Slf4j
final class ExternalController implements AutoCloseable {
	private final Consumer<String> event;
	private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
		Thread thread = new Thread(task, "HD Extended display");
		thread.setDaemon(true);
		return thread;
	});
	private final StringBuilder line = new StringBuilder();
	private volatile byte[] requested;
	private volatile boolean closed;
	private boolean started;
	private boolean blocked;
	private Process process;
	private byte[] sent;
	private String lastReportedColor;
	private volatile byte[] mask;
	private byte[] sentMask;
	private long lastMask;

	// No pipe I/O on the render thread. Never keep the supplied interface pixels.
	void protectInterface(java.awt.Canvas canvas, int[] pixels, int width, int height) {
		byte[] state = requested;
		if (closed || state == null || (state[1] & 17) != 17 ||
			(state[2] == 1 && ((state[1] & 4) == 0 || state[3] == 0) && (state[1] & 192) == 0)) return;
		long now = System.nanoTime();
		if (now - lastMask < 50_000_000L && lastMask != 0) return;
		lastMask = now;
		byte[] next = InterfaceMask.capture(canvas, pixels, width, height);
		if (next != null) mask = next;
	}

	ExternalController(Consumer<String> event) {
		this.event = event;
	}

	static byte[] packet(HdExtendedConfig config, boolean loggedIn) {
		int flags = (config.externalEnabled() ? 1 : 0) | (config.adaptiveFrames() ? 2 : 0)
			| (config.externalNeural() ? 4 : 0)
			| (loggedIn ? 16 : 0) | (config.preview() == HdExtendedConfig.Preview.SPLIT ? 32 : 0) |
			(config.colorMode().ordinal() << 6);
		return new byte[] { 1, (byte) flags, (byte) config.frameGeneration().factor,
			(byte) Math.max(0, Math.min(config.neuralStrength(), 100)) };
	}

	synchronized void update(HdExtendedConfig config, boolean loggedIn) {
		if (closed) return;
		requested = packet(config, loggedIn);
		if (!started && config.externalEnabled()) {
			started = true;
			worker.scheduleWithFixedDelay(this::poll, 0, 16, TimeUnit.MILLISECONDS);
		}
	}

	static Process launch(Path file, boolean probe) throws IOException {
		if (!file.isAbsolute() || !Files.isRegularFile(file))
			throw new IOException("Missing DEV display helper");
		ProcessBuilder builder = new ProcessBuilder(file.toString(), probe ? "--probe" : "--dev",
			Long.toString(ProcessHandle.current().pid()));
		if (probe) builder.command().remove(2);
		builder.directory(file.getParent().toFile());
		Set<String> allowed = Set.of("systemroot", "windir", "temp", "tmp", "localappdata", "userprofile", "systemdrive");
		builder.environment().keySet().removeIf(k -> !allowed.contains(k.toLowerCase(java.util.Locale.ROOT)));
		builder.redirectErrorStream(true);
		return builder.start();
	}

	private void post(String message) {
		SwingUtilities.invokeLater(() -> {
			if (!closed) event.accept(message);
		});
	}

	private void poll() {
		try {
			byte[] state = requested;
			if (closed || state == null) return;
			boolean enabled = (state[1] & 1) != 0;
			if (!enabled) blocked = false;
			if ((state[1] & 17) != 17) mask = null;
			if (process == null) {
				if (blocked || !enabled || (state[1] & 16) == 0) return;
				String executable = System.getProperty("hdextended.display");
				if (executable == null) throw new IOException("Display available only in RuneLite DEV");
				process = launch(Path.of(executable), false);
				line.setLength(0);
				sent = null;
				sentMask = null;
				lastReportedColor = null;
			}

			InputStream in = process.getInputStream();
			while (in.available() > 0) {
				int c = in.read();
				if (c < 0) break;
				if (c == '\n') {
					String message = line.toString();
					line.setLength(0);
					if (message.startsWith("COLOR ")) {
						if (!message.equals(lastReportedColor)) post(message);
						lastReportedColor = message;
					} else if (message.startsWith("KEY ") || message.startsWith("KEY_BUSY ") || message.startsWith("FPS ") || message.startsWith("TIMING ")) post(message);
					else if (!message.isBlank()) log.debug("HD Extended display {}", message);
				} else if (c != '\r' && line.length() < 200) {
					line.append((char) c);
				}
			}
			if (!process.isAlive()) {
				int exit = process.exitValue();
				stop();
				blocked = true;
				post(exit == 0 ? "EXIT" : exit == 6 ? "BORDER_REQUIRED" : "ERROR");
				return;
			}
			if (!Arrays.equals(state, sent)) {
				if (sent == null || ((state[1] ^ sent[1]) & 192) != 0 || ((state[1] ^ sent[1]) & 1) != 0)
					lastReportedColor = null;
				process.getOutputStream().write(state);
				process.getOutputStream().flush();
				sent = state;
			}
			byte[] latest = mask;
			if (latest != null && !Arrays.equals(latest, sentMask)) {
				process.getOutputStream().write(latest);
				process.getOutputStream().flush();
				sentMask = latest;
			}
		} catch (IOException | RuntimeException ex) {
			log.warn("Cannot communicate with HD Extended display", ex);
			stop();
			blocked = true;
			post("ERROR");
		}
	}

	private void stop() {
		if (process == null) return;
		Process child = process;
		process = null;
		try {
			child.getOutputStream().close();
			if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroy();
		} catch (IOException ex) {
			child.destroy();
		} catch (InterruptedException ex) {
			child.destroy();
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public synchronized void close() {
		if (closed) return;
		closed = true;
		worker.execute(this::stop);
		worker.shutdown();
	}
}
