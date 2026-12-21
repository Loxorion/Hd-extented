package hdextended;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup("hdextended")
public interface HdExtendedConfig extends Config {
	String VERSION = "0.7.0";

	@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
	@interface Portuguese {
		String name();
		String tip();
	}

	enum Language {
		ENGLISH("English"), PORTUGUESE("Português");
		private final String label;
		Language(String label) { this.label = label; }
		@Override public String toString() { return label; }
	}

	@Portuguese(name = "HD Extended v" + VERSION, tip = "Idioma e perfis gráficos do HD Extended e do 117 HD.")
	@ConfigSection(name = "HD Extended v" + VERSION, description = "Language and graphics profiles for HD Extended and 117 HD.", position = -1)
	String PROFILES = "profiles";

	@Portuguese(name = "Idioma", tip = "Salvo neste perfil do RuneLite. Importar gráficos preserva o idioma.")
	@ConfigItem(keyName = "language", name = "Language", section = PROFILES, position = 0,
		description = "Saved in this RuneLite profile. Importing graphics preserves the language.")
	default Language language() { return Language.ENGLISH; }

	enum Preview {
		NORMAL("Normal"),
		SPLIT("Compare");

		private final String label;

		Preview(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	@Portuguese(name = "Visualização", tip = "Comparar mostra 117 HD à esquerda e HD Extended à direita.")
	@ConfigItem(
		keyName = "preview",
		name = "View",
		description = "Compare shows 117 HD on the left and HD Extended on the right.",
		position = 0
	)
	default Preview preview() {
		return Preview.NORMAL;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Nitidez", tip = "Realça detalhes finos das texturas. Reduza se as bordas cintilarem em movimento.")
	@ConfigItem(
		keyName = "extendedSharpness",
		name = "Sharpness",
		description = "Enhances fine texture details. Reduce if edges shimmer in motion.",
		position = 1
	)
	default int extendedSharpness() {
		return 40;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Relevo local", tip = "Aumenta o contraste entre áreas vizinhas em duas escalas, destacando volumes e materiais.")
	@ConfigItem(
		keyName = "clarity",
		name = "Clarity",
		description = "Increases local contrast at two scales to bring out shapes and materials.",
		position = 2
	)
	default int clarity() {
		return 55;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Brilho difuso", tip = "Espalha luz ao redor de regiões luminosas, como tochas e reflexos. Pode clarear a neve.")
	@ConfigItem(
		keyName = "bloom",
		name = "Bloom",
		description = "Spreads light around bright areas such as torches and reflections. Can brighten snow.",
		position = 3
	)
	default int bloom() {
		return 25;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "GTAO", tip = "Escurece encontros de superfícies próximas. Requer o renderizador moderno do 117 HD em perspectiva.")
	@ConfigItem(
		keyName = "extendedContactOcclusion",
		name = "GTAO",
		description = "Darkens contact areas. Requires the modern 117 HD renderer with perspective.",
		position = 4
	)
	default int extendedContactOcclusion() {
		return 40;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Luz indireta", tip = "SSGI estima a luz refletida por superfícies vizinhas visíveis na tela. Requer profundidade.")
	@ConfigItem(
		keyName = "indirectLight",
		name = "Indirect light",
		description = "SSGI estimates reflected light from nearby visible surfaces. Requires depth.",
		position = 5
	)
	default int indirectLight() {
		return 35;
	}

	enum Reconstruction {
		STANDARD("Standard"), NEURAL("Local neural"), LANCZOS("Lanczos 2"), OPTI_FSR("Opti • FSR 1");

		private final String label;
		Reconstruction(String label) { this.label = label; }

		@Override
		public String toString() { return label; }
	}

	@Portuguese(name = "Reconstrução", tip = "Opti usa os filtros FSR 1 do OptiScaler em OpenGL. EASU amplia abaixo de 100% de Game resolution. RCAS realça a resolução nativa. Sem a DLL do OptiScaler.")
	@ConfigItem(keyName = "reconstruction", name = "Reconstruction", position = 6,
		description = "Opti uses FSR 1 filters in OpenGL. EASU upscales below 100% game resolution. RCAS sharpens at native resolution.")
	default Reconstruction reconstruction() { return Reconstruction.STANDARD; }

	enum FrameGeneration {
		OFF("Off", 1), X2("2x", 2), X3("3x", 3), X4("4x", 4);
		private final String label;
		final int factor;

		FrameGeneration(String label, int factor) {
			this.label = label;
			this.factor = factor;
		}

		@Override
		public String toString() { return label; }
	}

	@Portuguese(name = "Processamento externo", tip = "O RuneLite DEV controla o processamento em segundo plano. Ctrl+Alt+F12 encerra.")
	@ConfigSection(name = "External processing", position = 7,
		description = "RuneLite DEV manages processing in the background. Ctrl+Alt+F12 stops it.")
	String EXTERNAL = "external";

	@Portuguese(name = "Ativar", tip = "Captura apenas este RuneLite DEV enquanto você joga. O Windows exibe uma borda colorida. Ctrl+Alt+F12 encerra.")
	@ConfigItem(keyName = "externalEnabled", name = "Enable", position = 0, section = EXTERNAL,
		description = "Captures only this RuneLite DEV window while playing. Windows displays a colored border. Ctrl+Alt+F12 stops capture.")
	default boolean externalEnabled() { return false; }

	@Portuguese(name = "Frame Generation", tip = "Interpola imagens capturadas. Desligado mantém a imagem real. Pode acrescentar latência e rastros.")
	@ConfigItem(keyName = "frameGeneration", name = "Frame generation", position = 1, section = EXTERNAL,
		description = "Interpolates captured frames. May introduce latency and ghosting.")
	default FrameGeneration frameGeneration() { return FrameGeneration.X4; }

	@Portuguese(name = "Multiplicador adaptativo", tip = "Ajusta o multiplicador até o limite escolhido conforme a frequência do monitor. Desmarcar força o valor fixo e pode aumentar o atraso.")
	@ConfigItem(keyName = "adaptiveFrames", name = "Adaptive multiplier", position = 2, section = EXTERNAL,
		description = "Adjusts to the display refresh rate up to the selected limit. A fixed multiplier can add latency.")
	default boolean adaptiveFrames() { return true; }

	@Portuguese(name = "Filtro neural", tip = "Realça os detalhes da imagem capturada com uma rede local. Independente do DLSS.")
	@ConfigItem(keyName = "externalNeural", name = "Neural filter", position = 3, section = EXTERNAL,
		description = "Enhances captured details using a local network independent of DLSS.")
	default boolean externalNeural() { return false; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Intensidade neural", tip = "Controla a força do filtro neural externo.")
	@ConfigItem(keyName = "neuralStrength", name = "Neural strength", position = 4, section = EXTERNAL,
		description = "Adjusts the external neural filter.")
	default int neuralStrength() { return 65; }

	@Portuguese(name = "Mostrar FPS", tip = "Mostra somente o FPS de saída no canto superior direito durante a interpolação.")
	@ConfigItem(keyName = "externalFps", name = "Show output FPS", position = 5, section = EXTERNAL,
		description = "Shows only the measured output FPS in the upper right while interpolating.")
	default boolean externalFps() { return true; }

	@Portuguese(name = "Inicialização automática", tip = "Lembra o estado de Ativar na próxima abertura do DEV. A captura só começa após entrar no jogo.")
	@ConfigItem(keyName = "externalAutoStart", name = "Auto start", position = 6, section = EXTERNAL,
		description = "Remembers Enable when restarting DEV. Capture starts only after login.")
	default boolean externalAutoStart() { return true; }

	@Portuguese(name = "Água", tip = "Material, ondas e reflexos em perspectiva")
	@ConfigSection(name = "Water", description = "Water surface, waves and reflections in perspective.", position = 8)
	String WATER = "water";

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Água natural", tip = "Controla a absorção de luz, a refração do fundo e os detalhes da superfície. Zero restaura o material do 117 HD.")
	@ConfigItem(keyName = "naturalWater", name = "Natural water", section = WATER, position = 0,
		description = "Adjusts absorption, refraction and surface detail. Zero restores the 117 HD material.")
	default int naturalWater() { return 75; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Ondas", tip = "Controla a inclinação das ondas que distorcem os reflexos e o fundo.")
	@ConfigItem(keyName = "waves", name = "Waves", section = WATER, position = 1,
		description = "Adjusts wave slopes that distort reflections and the water bed.")
	default int waves() { return 45; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Espuma", tip = "Espuma fina em águas rasas e perto das margens. Depende de Água natural.")
	@ConfigItem(keyName = "foam", name = "Foam", section = WATER, position = 2,
		description = "Adds fine foam in shallow areas and near shorelines. Requires Natural water.")
	default int foam() { return 40; }

	@Portuguese(name = "Traçar refração", tip = "Segue o raio refratado até o leito visível. Melhora desníveis em águas rasas. Usa mais GPU e requer Água natural.")
	@ConfigItem(keyName = "traceBed", name = "Trace refraction", section = WATER, position = 3,
		description = "Traces refraction to the visible bed for shallow water detail. Uses more GPU and requires Natural water.")
	default boolean traceBed() { return false; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Reflexos SSR", tip = "SSR reflete objetos visíveis na água do 117 HD. Requer o renderizador moderno em perspectiva.")
	@ConfigItem(
		keyName = "waterReflections",
		section = WATER,
		name = "SSR reflections",
		description = "Reflects visible objects on water. Requires the modern 117 HD renderer with perspective.",
		position = 6
	)
	default int waterReflections() {
		return 45;
	}
}
