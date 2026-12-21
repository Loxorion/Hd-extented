package hdextended;

import com.google.gson.Gson;
import hdextended.HdExtendedConfig.Language;
import hdextended.HdExtendedConfig.Portuguese;
import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerEvent;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.filechooser.FileSystemView;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.LinkBrowser;
import rs117.hd.HdPluginConfig;

/** RuneLite 1.13 uses static annotation labels. Scope the live translation to our own language row. */
final class GraphicsPanel implements AutoCloseable {
	private static final String TWITCH_URL = "https://www.twitch.tv/Loxorion";
	private final HdExtendedConfig config;
	private final Consumer<String> browse;
	private final ConfigManager manager;
	private final GraphicsProfiles profiles;
	private WeakReference<Container> panel = new WeakReference<>(null);
	private boolean closed;
	private String dimensions;
	private boolean updating;
	private boolean pending;
	private java.util.Map<String, String> previousCustom;
	private final JLabel timingLabel = new JLabel("", SwingConstants.CENTER);
	private final Timer timingExpiry = new Timer(2200, e -> clearTiming());
	private int[] lastTiming;
	private String colorState;
	private final JLabel colorLabel = new JLabel("", SwingConstants.CENTER);
	private final JLabel resolutionLabel = new JLabel("", SwingConstants.CENTER);
	private final JComboBox<RenderPreset> preset = new JComboBox<>(RenderPreset.values());
	private final AWTEventListener added = event -> {
		if (event.getID() != ContainerEvent.COMPONENT_ADDED) return;
		Component child = ((ContainerEvent) event).getChild();
		if (isLanguage(child)) SwingUtilities.invokeLater(() -> attach(child));
	};

	GraphicsPanel(Gson gson, HdExtendedConfig config, ConfigManager manager) {
		this(gson, config, manager, LinkBrowser::browse);
	}

	GraphicsPanel(Gson gson, HdExtendedConfig config, ConfigManager manager, Consumer<String> browse) {
		this.config = config;
		this.browse = browse;
		timingExpiry.setRepeats(false);
		timingLabel.setVisible(false);
		timingLabel.setName("hdextended.timing");
		timingLabel.setForeground(new java.awt.Color(121, 218, 195));
		colorLabel.setVisible(false);
		colorLabel.setForeground(new java.awt.Color(121, 218, 195));
		this.manager = manager;
		profiles = new GraphicsProfiles(gson, config, manager.getConfig(HdPluginConfig.class));
		preset.addActionListener(e -> selectPreset((RenderPreset) preset.getSelectedItem()));
	}

	void timing(String value) {
		if (closed) return;
		String[] fields = value.split(" ");
		if (fields.length != 4) return;
		int[] values = new int[4];
		try {
			for (int i = 0; i < fields.length; i++) {
				values[i] = Integer.parseInt(fields[i]);
				if (values[i] < 0) return;
			}
		} catch (NumberFormatException ignored) { return; }
		if (values[1] == 0) { clearTiming(); return; }
		lastTiming = values;
		renderTiming(config.language() == Language.PORTUGUESE);
		timingExpiry.restart();
	}

	private void clearTiming() {
		lastTiming = null;
		timingLabel.setVisible(false);
	}

	private void renderTiming(boolean pt) {
		if (lastTiming == null) return;
		timingLabel.setText(String.format(pt ? Locale.forLanguageTag("pt-BR") : Locale.US,
			pt ? "<html>Captura → saída %.1f ms<br>Intervalo P95 %.1f ms</html>"
				: "<html>Capture → output %.1f ms<br>P95 interval %.1f ms</html>",
			lastTiming[0] / 1000.0, lastTiming[1] / 1000.0));
		timingLabel.setToolTipText(pt
			? "<html>Tempo médio da captura ao envio. Exclui o atraso de entrada e da tela.<br>95% dos intervalos ficaram até o P95.<br>Quadros gerados no período " + lastTiming[2] + " · Intermediários pulados " + lastTiming[3] + "</html>"
			: "<html>Mean capture to submission time. Excludes input and scanout.<br>95% of intervals were at or below P95.<br>Generated frames this period " + lastTiming[2] + " · Skipped intermediates " + lastTiming[3] + "</html>");
		timingLabel.setVisible(true);
	}

	void colorStatus(String status) {
		if (closed) return;
		colorState = status;
		renderColorStatus(config.language() == Language.PORTUGUESE);
	}

	private void renderColorStatus(boolean pt) {
		boolean visible = colorState != null && config.externalEnabled() &&
			config.colorMode() != HdExtendedConfig.ColorMode.NORMAL;
		colorLabel.setVisible(visible);
		if (!visible) return;
		switch (colorState) {
			case "HDR": colorLabel.setText(pt ? "Saída HDR scRGB ativa" : "HDR scRGB output active"); break;
			case "SDR": colorLabel.setText(pt ? "Saída SDR ativa" : "SDR output active"); break;
			case "SDR_FALLBACK": colorLabel.setText(pt ? "HDR indisponível • saída SDR" : "HDR unavailable • SDR output"); break;
			default: colorLabel.setVisible(false);
		}
	}

	void resolution(String value) {
		SwingUtilities.invokeLater(() -> {
			if (closed) return;
			dimensions = value;
			resolutionLabel.setText(value);
		});
	}

	private java.util.Map<String, String> currentValues() {
		return profiles.snapshot(RenderPreset.BALANCED.settings().keySet());
	}

	private void selectPreset(RenderPreset choice) {
		if (closed || updating || choice == null) return;
		var before = currentValues();
		if (choice == RenderPreset.CUSTOM && previousCustom == null) return;
		if (RenderPreset.matching(before) == RenderPreset.CUSTOM) previousCustom = before;
		try {
			updating = true;
			profiles.apply(manager, choice == RenderPreset.CUSTOM ? previousCustom : choice.settings());
			if (choice == RenderPreset.CUSTOM) previousCustom = null;
			syncInputs();
		} finally {
			updating = false;
		}
	}

	void settingsChanged(String key) {
		if (!RenderPreset.controls(key) && !key.startsWith("external") && !"frameGeneration".equals(key) && !"frameMode".equals(key)) return;
		SwingUtilities.invokeLater(() -> {
			if (closed || pending || panel.get() == null) return;
			pending = true;
			SwingUtilities.invokeLater(() -> {
				pending = false;
				if (!closed) syncInputs();
			});
		});
	}

	void start(Container window) {
		Toolkit.getDefaultToolkit().addAWTEventListener(added, AWTEvent.CONTAINER_EVENT_MASK);
		if (window != null) visit(window, child -> {
			if (isLanguage(child)) attach(child);
		});
	}

	private static boolean isLanguage(Component component) {
		return component instanceof JComboBox && ((JComboBox<?>) component).getSelectedItem() instanceof Language;
	}

	private void attach(Component language) {
		if (closed) return;
		Container root = SwingUtilities.getAncestorOfClass(PluginPanel.class, language);
		if (root == null) return;
		panel = new WeakReference<>(root);
		translate(root, config.language() == Language.PORTUGUESE, true);
	}

	void refresh() {
		SwingUtilities.invokeLater(() -> {
			Container root = panel.get();
			if (!closed && root != null) translate(root, config.language() == Language.PORTUGUESE, true);
		});
	}

	@Override public void close() {
		closed = true;
		timingExpiry.stop();
		clearTiming();
		Toolkit.getDefaultToolkit().removeAWTEventListener(added);
		Container root = panel.get();
		if (root != null) translate(root, false, false);
		panel.clear();
	}

	private static void visit(Container root, Consumer<Component> fn) {
		for (Component c : root.getComponents()) {
			fn.accept(c);
			if (c instanceof Container && !(c instanceof JComboBox || c instanceof AbstractButton || c instanceof JSpinner))
				visit((Container) c, fn);
		}
	}

	void translate(Container root, boolean pt, boolean active) {
		visit(root, c -> {
			if (c instanceof JButton) {
				JButton button = (JButton) c;
				if ("Reset".equals(button.getText()) || "Redefinir".equals(button.getText()))
					button.setText(pt ? "Redefinir" : "Reset");
				if ("Back".equals(button.getText()) || "Voltar".equals(button.getText()))
					button.setText(pt ? "Voltar" : "Back");
			}
			if (!(c instanceof JLabel)) return;
			JLabel label = (JLabel) c;
			for (var field : HdExtendedConfig.class.getFields()) {
				ConfigSection section = field.getAnnotation(ConfigSection.class);
				if (section != null && rename(label, section.name(), section.description(),
					field.getAnnotation(Portuguese.class), pt)) return;
			}
			for (Method m : HdExtendedConfig.class.getDeclaredMethods()) {
				ConfigItem item = m.getAnnotation(ConfigItem.class);
				if (item == null || !rename(label, item.name(), item.description(), m.getAnnotation(Portuguese.class), pt)) continue;
				for (Component input : label.getParent().getComponents()) {
					if (input instanceof JComboBox) {
						JComboBox<?> box = (JComboBox<?>) input;
						if (isLanguage(box)) buttons(label.getParent().getParent(), pt, active);
						else {
							localizeOptions(box, pt);
							if ("frameGeneration".equals(item.keyName())) {
								Container section = label.getParent().getParent();
								if (!active) section.remove(timingLabel);
								else {
									if (timingLabel.getParent() != section) section.add(timingLabel, 0);
									renderTiming(pt);
								}
							}
							if ("colorMode".equals(item.keyName())) {
								Container section = label.getParent().getParent();
								if (!active) section.remove(colorLabel);
								else {
									if (colorLabel.getParent() != section) section.add(colorLabel, 0);
									renderColorStatus(pt);
								}
							}
							if ("renderScale".equals(item.keyName())) scalePanel(label.getParent().getParent(), pt, active);
						}
					} else if (input instanceof JSpinner && "fpsLimit".equals(item.keyName())) {
						label.getParent().setVisible(!active || config.frameMode() == HdExtendedConfig.FrameMode.LIMITED);
					} else if (input instanceof JSpinner && "customScale".equals(item.keyName())) {
						label.getParent().setVisible(!active || config.renderScale() == HdExtendedConfig.RenderScale.CUSTOM);
					}
				}
				return;
			}
		});
		root.revalidate();
		root.repaint();
	}

	private static boolean rename(JLabel label, String name, String tip, Portuguese local, boolean pt) {
		if (!name.equals(label.getText()) && !local.name().equals(label.getText())) return false;
		label.setText(pt ? local.name() : name);
		label.setToolTipText("<html>" + label.getText() + ":<br>" + (pt ? local.tip() : tip) + "</html>");
		return true;
	}

	static String option(Object value, boolean pt) {
		if (pt) {
			if (value instanceof RenderPreset) return ((RenderPreset) value).portuguese;
			if (value == HdExtendedConfig.RenderScale.CUSTOM) return "Personalizada";
			if (value == HdExtendedConfig.RenderScale.NATIVE) return "Nativa 100%";
			if (value == HdExtendedConfig.FrameMode.UNLOCKED) return "Livre";
			if (value == HdExtendedConfig.FrameMode.LIMITED) return "Limitado";
			if (value == HdExtendedConfig.Preview.SPLIT) return "Comparar";
			if (value == HdExtendedConfig.FrameGeneration.OFF) return "Desligado";
			if (value == HdExtendedConfig.Reconstruction.STANDARD) return "Padrão";
			if (value == HdExtendedConfig.Reconstruction.NEURAL) return "Neural local";
			if (value == HdExtendedConfig.Reconstruction.NEURAL_SR) return "Super-resolução neural";
			if (value == HdExtendedConfig.ColorMode.NORMAL) return "Padrão";
			if (value == HdExtendedConfig.ColorMode.FORCE_HDR) return "SDR para HDR";
			if (value == HdExtendedConfig.ColorMode.FORCE_SDR) return "HDR para SDR";
		}
		return String.valueOf(value);
	}

	private static void localizeOptions(JComboBox<?> box, boolean pt) {
		if (box.getClientProperty("hdextended.tip") == null) {
			java.awt.event.ItemListener tip = e -> {
				if (e.getStateChange() == java.awt.event.ItemEvent.SELECTED)
					SwingUtilities.invokeLater(() -> box.setToolTipText(option(box.getSelectedItem(),
						Boolean.TRUE.equals(box.getClientProperty("hdextended.pt")))));
			};
			box.addItemListener(tip);
			box.putClientProperty("hdextended.tip", tip);
		}
		box.putClientProperty("hdextended.pt", pt);
		box.setRenderer(new DefaultListCellRenderer() {
			@Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
				return super.getListCellRendererComponent(list, option(value, pt), index, selected, focus);
			}
		});
		box.setPreferredSize(null);
		box.setToolTipText(option(box.getSelectedItem(), pt));
	}

	private void scalePanel(Container section, boolean pt, boolean active) {
		for (Component c : section.getComponents())
			if ("hdextended.scale".equals(c.getName())) section.remove(c);
		if (!active) return;
		var header = new JPanel(new GridLayout(2, 1, 0, 3));
		header.setName("hdextended.scale");
		var row = new JPanel(new java.awt.BorderLayout());
		row.add(new JLabel(pt ? "Predefinição" : "Preset"), java.awt.BorderLayout.CENTER);
		updating = true;
		try {
			preset.setSelectedItem(RenderPreset.matching(currentValues()));
		} finally {
			updating = false;
		}
		localizeOptions(preset, pt);
		row.add(preset, java.awt.BorderLayout.EAST);
		header.add(row);
		resolutionLabel.setText(dimensions != null ? dimensions : pt ? "Aguardando cena 3D" : "Waiting for 3D scene");
		resolutionLabel.setForeground(new java.awt.Color(121, 218, 195));
		resolutionLabel.setToolTipText(pt ? "Resolução interna → área do jogo" : "Render resolution → game viewport");
		header.add(resolutionLabel);
		section.add(header, 0);
	}

	private void buttons(Container section, boolean pt, boolean active) {
		for (Component c : section.getComponents())
			if ("hdextended.profiles".equals(c.getName()) || "hdextended.about".equals(c.getName())) section.remove(c);
		if (!active) return;
		JPanel grid = new JPanel(new GridLayout(2, 2, 4, 4));
		grid.setName("hdextended.profiles");
		String[] names = pt ? new String[]{"Salvar", "Carregar", "Importar…", "Exportar…"}
			: new String[]{"Save", "Load", "Import…", "Export…"};
		for (int i = 0; i < names.length; i++) {
			JButton button = new JButton(names[i]);
			boolean save = i == 0 || i == 3, local = i < 2;
			button.addActionListener(e -> choose(button, pt, save, local));
			grid.add(button);
		}
		section.add(grid);
		section.add(aboutPanel(pt));
	}

	private JPanel aboutPanel(boolean pt) {
		var about = new JPanel(new GridLayout(2, 1, 0, 4));
		about.setName("hdextended.about");
		about.setOpaque(false);
		about.setBorder(BorderFactory.createTitledBorder(pt ? "Sobre" : "About"));
		about.add(new JLabel("Desenvolvido por Loxorion.", SwingConstants.CENTER));
		var link = new JButton("Twitch.tv/Loxorion");
		link.setName("hdextended.twitch");
		link.setToolTipText(TWITCH_URL);
		link.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
		link.addActionListener(e -> browse.accept(TWITCH_URL));
		about.add(link);
		return about;
	}

	private void choose(JButton owner, boolean pt, boolean save, boolean local) {
		try {
			Path documents = FileSystemView.getFileSystemView().getDefaultDirectory().toPath();
			Path folder = local ? Files.createDirectories(documents.resolve("HD Extended")) : documents;
			if (local && save) {
				String name = JOptionPane.showInputDialog(owner, pt ? "Nome do perfil gráfico" : "Graphics profile name");
				if (name == null || closed) return;
				name = name.strip();
				if (name.length() > 80 || !name.matches("[\\p{L}\\p{N}_-][\\p{L}\\p{N} _.-]*"))
					throw new IOException("Invalid name");
				Path target = folder.resolve(name + ".json");
				boolean exists = Files.exists(target);
				if (exists && !confirm(owner, (pt ? "Substituir " : "Replace ") + target.getFileName() + "?")) return;
				profiles.save(target, exists);
				return;
			}
			JFileChooser chooser = new JFileChooser(folder.toFile());
			chooser.setDialogTitle(HdExtendedConfig.DISPLAY_NAME + " • " + owner.getText());
			chooser.setFileFilter(new FileNameExtensionFilter(HdExtendedConfig.DISPLAY_NAME + " (*.json)", "json"));
			chooser.setAcceptAllFileFilterUsed(false);
			if (save) chooser.setSelectedFile(folder.resolve("117hd Extended.json").toFile());
			int result = save ? chooser.showSaveDialog(owner) : chooser.showOpenDialog(owner);
			if (closed || result != JFileChooser.APPROVE_OPTION) return;
			Path file = chooser.getSelectedFile().toPath();
			if (save) {
				if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
					file = file.resolveSibling(file.getFileName() + ".json");
				boolean replace = Files.exists(file);
				if (replace && !confirm(owner, (pt ? "Substituir " : "Replace ") + file.getFileName() + "?")) return;
				profiles.save(file, replace);
			} else {
				var values = profiles.read(file);
				if (!confirm(owner, pt ? "Aplicar os ajustes gráficos do 117hd Extended e do 117 HD?"
					: "Apply 117hd Extended and 117 HD graphics settings?")) return;
				profiles.apply(manager, values);
				previousCustom = null;
				syncInputs();
			}
		} catch (RuntimeException | IOException e) {
			JOptionPane.showMessageDialog(owner, save
				? (pt ? "Não foi possível salvar o arquivo." : "Could not save the file.")
				: (pt ? "Confira o arquivo e o formato do perfil gráfico." : "Check the graphics profile file and format."),
				HdExtendedConfig.DISPLAY_NAME, JOptionPane.ERROR_MESSAGE);
		}
	}

	private boolean confirm(Component parent, String message) {
		return JOptionPane.showConfirmDialog(parent, message, HdExtendedConfig.DISPLAY_NAME, JOptionPane.YES_NO_OPTION)
			== JOptionPane.YES_OPTION && !closed;
	}

	// The native config panel reads its values only when it is built.
	private void syncInputs() {
		Container root = panel.get();
		if (root == null) return;
		visit(root, c -> {
			if (!(c instanceof JLabel)) return;
			String name = ((JLabel) c).getText();
			for (Method m : HdExtendedConfig.class.getDeclaredMethods()) {
				ConfigItem item = m.getAnnotation(ConfigItem.class);
				if (item == null || !(item.name().equals(name) || m.getAnnotation(Portuguese.class).name().equals(name))) continue;
				try {
					Object value = m.invoke(config);
					for (Component input : c.getParent().getComponents()) {
						if (input instanceof JComboBox) ((JComboBox<?>) input).setSelectedItem(value);
						if (input instanceof JSpinner) ((JSpinner) input).setValue(value);
						if (input instanceof JCheckBox) ((JCheckBox) input).setSelected((boolean) value);
					}
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			}
		});
		refresh();
	}
}
