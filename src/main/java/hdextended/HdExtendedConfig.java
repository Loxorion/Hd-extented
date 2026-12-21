package hdextended;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup("hdextended")
public interface HdExtendedConfig extends Config {
	String VERSION = "0.10.0";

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
	@ConfigSection(name = "HD Extended v" + VERSION, description = "Language and graphics profiles for HD Extended and 117 HD.", position = -2)
	String PROFILES = "profiles";

	@Portuguese(name = "Idioma", tip = "Salvo neste perfil do RuneLite. Importar gráficos preserva o idioma.")
	@ConfigItem(keyName = "language", name = "Language", section = PROFILES, position = 0,
		description = "Saved in this RuneLite profile. Importing graphics preserves the language.")
	default Language language() { return Language.ENGLISH; }

	enum RenderScale {
		INHERIT("117 HD", 0), NATIVE("Native 100%", 0),
		HD("720p → 1080p", 720), QHD("1080p → 2K", 1080), UHD("2K → 4K", 1440),
		CUSTOM("Custom", 0);

		private final String label;
		private final int inputHeight;

		RenderScale(String label, int inputHeight) {
			this.label = label;
			this.inputHeight = inputHeight;
		}

		float factor(float original, int outputHeight, int custom) {
			if (this == INHERIT) return original;
			if (this == CUSTOM) return Math.max(50, Math.min(150, custom)) / 100f;
			if (this == NATIVE || outputHeight <= inputHeight) return 1f;
			return (float) inputHeight / outputHeight;
		}

		@Override public String toString() { return label; }
	}

	@Portuguese(name = "Resolução e qualidade", tip = "A escala afeta a cena 3D. Textos e menus permanecem na resolução da interface.")
	@ConfigSection(name = "Resolution and quality", description = "Scales the 3D scene only. Menus and text retain their UI resolution.", position = -1)
	String SCALING = "scaling";

	@Portuguese(name = "Escala", tip = "Escolhe a altura interna da cena. 2K equivale a 1440p. A saída acompanha a janela, sem esticar a imagem.")
	@ConfigItem(keyName = "renderScale", name = "Scale", section = SCALING, position = 0,
		description = "Select the internal scene height. 2K means 1440p. Output follows the game viewport and preserves its aspect ratio.")
	default RenderScale renderScale() { return RenderScale.INHERIT; }

	@Range(min = 50, max = 150)
	@Units(Units.PERCENT)
	@Portuguese(name = "Escala manual", tip = "100% é a resolução da janela. Acima disso, a cena é reduzida para suavizar bordas e exige mais da GPU.")
	@ConfigItem(keyName = "customScale", name = "Custom scale", section = SCALING, position = 1,
		description = "100% is native. Higher values supersample the scene to smooth edges at a higher GPU cost.")
	default int customScale() { return 100; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Visibilidade ao longe", tip = "Reduz a névoa distante e respeita a distância de visão do 117 HD. Em zero, mantém a névoa do 117 HD antes da névoa suave. Use Comparar para ver a diferença.")
	@ConfigItem(keyName = "horizonClarity", name = "Horizon clarity", section = SCALING, position = 2,
		description = "Thins distant haze using the 117 HD draw distance. Zero preserves the original fog before soft mist. Use Compare to see the difference.")
	default int horizonClarity() { return 80; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Névoa suave", tip = "Adiciona névoa gradual na cor do horizonte do 117 HD. Zero desliga. Requer o renderizador moderno em perspectiva.")
	@ConfigItem(keyName = "softMist", name = "Soft mist", section = SCALING, position = 3,
		description = "Add gradual mist matching the 117 HD horizon. Zero disables it. Requires the modern perspective renderer.")
	default int softMist() { return 18; }

	@Range(min = 5, max = 120)
	@Portuguese(name = "Início da névoa", tip = "Distância horizontal em quadrados a partir da câmera. Aumente para manter mais terreno próximo nítido.")
	@ConfigItem(keyName = "mistStart", name = "Mist start", section = SCALING, position = 4,
		description = "Horizontal distance from the camera in tiles. Raise it to keep more nearby terrain clear.")
	default int mistStart() { return 28; }

	enum FrameMode {
		INHERIT("117 HD"), UNLOCKED("Unlocked"), VSYNC("V-Sync"), LIMITED("Limited");

		private final String label;
		FrameMode(String label) { this.label = label; }
		@Override public String toString() { return label; }
	}

	@Portuguese(name = "FPS do jogo", tip = "Controla a renderização antes da geração de quadros. O 117 HD mantém suas preferências.")
	@ConfigSection(name = "Game FPS", description = "Controls rendering before frame generation. Preserves your 117 HD settings.", position = 0)
	String FPS = "gameFps";

	@Portuguese(name = "Modo de FPS", tip = "117 HD usa a configuração original. Livre remove o limite do renderizador. V-Sync sincroniza com o monitor. Limitado usa o teto abaixo.")
	@ConfigItem(keyName = "frameMode", name = "FPS mode", section = FPS, position = 0,
		description = "117 HD uses its own settings. Unlocked removes the renderer cap. V-Sync syncs to the monitor. Limited uses the cap below.")
	default FrameMode frameMode() { return FrameMode.INHERIT; }

	@Range(min = 1, max = 999)
	@Portuguese(name = "Limite de FPS", tip = "Máximo de quadros renderizados por segundo. A geração de quadros pode mostrar uma taxa maior.")
	@ConfigItem(keyName = "fpsLimit", name = "FPS limit", section = FPS, position = 1,
		description = "Maximum rendered frames per second. Frame generation may display a higher rate.")
	default int fpsLimit() { return 120; }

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
		OFF("Off", 1), X2("2x", 2), X3("3x", 3), X4("4x", 4),
		X5("5x", 5), X6("6x", 6), X7("7x", 7), X8("8x", 8);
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

	@Portuguese(name = "Ativar", tip = "Processa apenas esta janela do DEV sem borda, mesmo sem foco. Pausa ao minimizar. Ctrl+Alt+F12 encerra.")
	@ConfigItem(keyName = "externalEnabled", name = "Enable", position = 0, section = EXTERNAL,
		description = "Processes only this DEV window without a border, even in the background. Pauses when minimized. Ctrl+Alt+F12 stops capture.")
	default boolean externalEnabled() { return false; }

	@Portuguese(name = "Frame Generation", tip = "Interpola até sete quadros por intervalo (8x). Valores altos podem causar atraso e rastros.")
	@ConfigItem(keyName = "frameGeneration", name = "Frame generation", position = 1, section = EXTERNAL,
		description = "Interpolates up to seven frames per interval (8x). Higher factors may add latency and ghosting.")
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

	@Portuguese(name = "Inicialização automática", tip = "Lembra o estado de Ativar na próxima abertura do DEV. A captura só começa após entrar no jogo.")
	@ConfigItem(keyName = "externalAutoStart", name = "Auto start", position = 5, section = EXTERNAL,
		description = "Remembers Enable when restarting DEV. Capture starts only after login.")
	default boolean externalAutoStart() { return true; }

	@Portuguese(name = "Atmosfera e clima", tip = "Nuvens volumétricas, solo molhado e iluminação cinematográfica.")
	@ConfigSection(name = "Atmosphere and weather", description = "Volumetric clouds, wet terrain and cinematic lighting.", position = 9)
	String ATMOSPHERE = "atmosphere";

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Nuvens volumétricas", tip = "Densidade das nuvens tridimensionais animadas no céu. Zero desliga. Requer céu 117 HD e perspectiva.")
	@ConfigItem(keyName = "volumetricClouds", name = "Volumetric clouds", section = ATMOSPHERE, position = 0,
		description = "Density of animated volumetric sky clouds. Zero disables. Requires the 117 HD sky and perspective.")
	default int volumetricClouds() { return 45; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Solo molhado e poças", tip = "Escurece o terreno úmido e cria poças em áreas planas, com brilho e reflexos visíveis na tela. Zero desliga.")
	@ConfigItem(keyName = "wetSurfaces", name = "Wet terrain and puddles", section = ATMOSPHERE, position = 1,
		description = "Darkens damp terrain and creates puddles on flatter ground, with specular light and screen-space reflections. Zero disables.")
	default int wetSurfaces() { return 30; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Iluminação cinematográfica", tip = "Ajusta contraste, luzes quentes e sombras frias, com brilho suave nas regiões iluminadas. Zero desliga.")
	@ConfigItem(keyName = "cinematicLighting", name = "Cinematic lighting", section = ATMOSPHERE, position = 2,
		description = "Adjusts contrast, warm highlights, cool shadows and soft highlight glow. Zero disables.")
	default int cinematicLighting() { return 45; }

	@Portuguese(name = "Natureza e materiais", tip = "Detalhes geométricos de vegetação e materiais, com LOD automático.")
	@ConfigSection(name = "Nature and materials", description = "Procedural vegetation geometry and material detail with automatic LOD.", position = 10)
	String NATURE = "nature";

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Árvores 3D", tip = "Acrescenta galhos e folhas tridimensionais a árvores reconhecidas. Zero desliga.")
	@ConfigItem(keyName = "trees3d", name = "3D trees", section = NATURE, position = 0,
		description = "Adds procedural branches and leaf geometry to recognized trees. Zero disables.")
	default int trees3d() { return 45; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Grama 3D", tip = "Acrescenta tufos de grama com movimento do vento em áreas verdes próximas.")
	@ConfigItem(keyName = "grass3d", name = "3D grass", section = NATURE, position = 1,
		description = "Adds wind-animated grass blades on nearby green terrain.")
	default int grass3d() { return 35; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Arbustos e flores 3D", tip = "Acrescenta folhas e pétalas a plantas reconhecidas.")
	@ConfigItem(keyName = "plants3d", name = "3D shrubs and flowers", section = NATURE, position = 2,
		description = "Adds leaves and petal geometry to recognized plants.")
	default int plants3d() { return 40; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Relevo de rochas e materiais", tip = "Detalhe procedural de madeira, rocha e alvenaria, com redução pela distância.")
	@ConfigItem(keyName = "materialDetail", name = "Rock and material relief", section = NATURE, position = 3,
		description = "Procedural wood, rock and masonry microrelief with distance filtering.")
	default int materialDetail() { return 40; }

	@Range(min = 8, max = 28)
	@Portuguese(name = "Distância LOD", tip = "Raio máximo de vegetação extra em quadrados. Reduz a geometria com a distância.")
	@ConfigItem(keyName = "natureDistance", name = "Nature LOD distance", section = NATURE, position = 4,
		description = "Maximum additional vegetation radius in tiles. Geometry complexity decreases with distance.")
	default int natureDistance() { return 18; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@Portuguese(name = "Raios solares volumétricos", tip = "Intensidade da dispersão das partículas do ar, com oclusão da cena visível.")
	@ConfigItem(keyName = "sunRays", name = "Volumetric sun rays", section = ATMOSPHERE, position = 3,
		description = "Intensity of atmospheric light scattering with visible scene occlusion.")
	default int sunRays() { return 40; }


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
