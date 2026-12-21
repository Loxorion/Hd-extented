package hdextended;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup("hdextended")
public interface HdExtendedConfig extends Config {
	enum Preview {
		NORMAL("Normal"),
		SPLIT("Comparar");

		private final String label;

		Preview(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	@ConfigItem(
		keyName = "preview",
		name = "Visualização",
		description = "Comparar mostra 117 HD à esquerda e HD Extended à direita.",
		position = 0
	)
	default Preview preview() {
		return Preview.NORMAL;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "extendedSharpness",
		name = "Nitidez",
		description = "Realça detalhes finos das texturas. Reduza se as bordas cintilarem em movimento.",
		position = 1
	)
	default int extendedSharpness() {
		return 40;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "clarity",
		name = "Relevo local",
		description = "Aumenta o contraste entre áreas vizinhas em duas escalas, destacando volumes e materiais.",
		position = 2
	)
	default int clarity() {
		return 55;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "bloom",
		name = "Brilho difuso",
		description = "Espalha luz ao redor de regiões luminosas, como tochas e reflexos. Pode clarear a neve.",
		position = 3
	)
	default int bloom() {
		return 25;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "extendedContactOcclusion",
		name = "GTAO",
		description = "Escurece encontros de superfícies próximas. Requer o renderizador moderno do 117 HD em perspectiva.",
		position = 4
	)
	default int extendedContactOcclusion() {
		return 40;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "indirectLight",
		name = "Luz indireta",
		description = "SSGI estima a luz refletida por superfícies vizinhas visíveis na tela. Requer profundidade.",
		position = 5
	)
	default int indirectLight() {
		return 35;
	}

	enum Reconstruction {
		STANDARD("Padrão"), NEURAL("Neural local"), LANCZOS("Lanczos 2"), OPTI_FSR("Opti • FSR 1");

		private final String label;
		Reconstruction(String label) { this.label = label; }

		@Override
		public String toString() { return label; }
	}

	@ConfigItem(keyName = "reconstruction", name = "Reconstrução", position = 6,
		description = "Opti usa os filtros FSR 1 do OptiScaler em OpenGL. EASU amplia abaixo de 100% de Game resolution. RCAS realça a resolução nativa. Sem a DLL do OptiScaler.")
	default Reconstruction reconstruction() { return Reconstruction.STANDARD; }

	enum FrameGeneration {
		OFF("Desligado", 1), X2("2x", 2), X3("3x", 3), X4("4x", 4);
		private final String label;
		final int factor;

		FrameGeneration(String label, int factor) {
			this.label = label;
			this.factor = factor;
		}

		@Override
		public String toString() { return label; }
	}

	@ConfigSection(name = "Processamento externo", position = 7,
		description = "O RuneLite DEV controla o processamento em segundo plano. Ctrl+Alt+F12 encerra.")
	String EXTERNAL = "external";

	@ConfigItem(keyName = "externalEnabled", name = "Ativar", position = 0, section = EXTERNAL,
		description = "Processa apenas a janela deste RuneLite DEV enquanto você joga. Pausa ao perder o foco.")
	default boolean externalEnabled() { return false; }

	@ConfigItem(keyName = "frameGeneration", name = "Frame Generation", position = 1, section = EXTERNAL,
		description = "Interpola imagens capturadas. Desligado mantém a imagem real. Pode acrescentar latência e rastros.")
	default FrameGeneration frameGeneration() { return FrameGeneration.X4; }

	@ConfigItem(keyName = "adaptiveFrames", name = "Multiplicador adaptativo", position = 2, section = EXTERNAL,
		description = "Ajusta o multiplicador até o limite escolhido conforme a frequência do monitor. Desmarcar força o valor fixo e pode aumentar o atraso.")
	default boolean adaptiveFrames() { return true; }

	@ConfigItem(keyName = "externalNeural", name = "Filtro neural", position = 3, section = EXTERNAL,
		description = "Realça os detalhes da imagem capturada com uma rede local. Independente do DLSS.")
	default boolean externalNeural() { return false; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "neuralStrength", name = "Intensidade neural", position = 4, section = EXTERNAL,
		description = "Controla a força do filtro neural externo.")
	default int neuralStrength() { return 65; }

	@ConfigItem(keyName = "externalFps", name = "Mostrar FPS", position = 5, section = EXTERNAL,
		description = "Mostra as imagens capturadas, enviadas e geradas por segundo.")
	default boolean externalFps() { return true; }

	@ConfigItem(keyName = "externalAutoStart", name = "Inicialização automática", position = 6, section = EXTERNAL,
		description = "Lembra o estado de Ativar na próxima abertura do DEV. A captura só começa após entrar no jogo.")
	default boolean externalAutoStart() { return true; }

	@ConfigSection(name = "Água", description = "Material, ondas e reflexos em perspectiva", position = 8)
	String WATER = "water";

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "naturalWater", name = "Água natural", section = WATER, position = 0,
		description = "Controla a absorção de luz, a refração do fundo e os detalhes da superfície. Zero restaura o material do 117 HD.")
	default int naturalWater() { return 75; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "waves", name = "Ondas", section = WATER, position = 1,
		description = "Controla a inclinação das ondas que distorcem os reflexos e o fundo.")
	default int waves() { return 45; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "foam", name = "Espuma", section = WATER, position = 2,
		description = "Espuma fina em águas rasas e perto das margens. Depende de Água natural.")
	default int foam() { return 40; }

	@ConfigItem(keyName = "traceBed", name = "Traçar refração", section = WATER, position = 3,
		description = "Segue o raio refratado até o leito visível. Melhora desníveis em águas rasas. Usa mais GPU e requer Água natural.")
	default boolean traceBed() { return false; }

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "waterReflections",
		section = WATER,
		name = "Reflexos SSR",
		description = "SSR reflete objetos visíveis na água do 117 HD. Requer o renderizador moderno em perspectiva.",
		position = 6
	)
	default int waterReflections() {
		return 45;
	}
}
