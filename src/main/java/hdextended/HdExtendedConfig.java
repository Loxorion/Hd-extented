package hdextended;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup("hdextended")
public interface HdExtendedConfig extends Config {
	enum Preview {
		NORMAL("Normal"),
		SPLIT("Comparar"),
		DIFFERENCE("Diferença"),
		OCCLUSION("GTAO"),
		INDIRECT("Luz indireta"),
		REFLECTIONS("Reflexos");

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
		description = "Comparar mostra 117 HD à esquerda e HD Extended à direita. Diferença amplia as mudanças em 5x. GTAO, Luz indireta e Reflexos isolam cada efeito.",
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

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "waterReflections",
		name = "Reflexos na água",
		description = "SSR reflete objetos visíveis na água do 117 HD. Requer o renderizador moderno em perspectiva.",
		position = 6
	)
	default int waterReflections() {
		return 45;
	}
}
