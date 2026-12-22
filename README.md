# HD Extended 0.13.1

Desenvolvido por Loxorion. [Twitch.tv/Loxorion](https://www.twitch.tv/Loxorion).

Complemento experimental para o 117 HD. Os dois plugins têm configurações independentes no RuneLite.

## Distribution status / Estado da distribuição

This is an experimental development build of HD Extended. It is not currently
available through the RuneLite Plugin Hub. It requires a local 117 HD presentation
bridge, and optional Windows frame generation uses a separate native executable.
The published 117 HD plugin does not currently expose this extension interface.

Plugin Hub submission requires approval of the rendering integration by the 117 HD
maintainers and review of the implementation against the [RuneLite Plugin Hub rules](https://github.com/runelite/runelite/wiki/Rejected-or-Rolled-Back-Features).
These rules restrict external processes, reflection, other plugins' settings and
core UI manipulation. The current implementation is for isolated development testing.

Esta é a edição experimental para desenvolvimento. A distribuição pelo Plugin Hub
depende de uma integração oficial do renderizador e da revisão dos recursos que
dependam de APIs restritas. Consulte os [requisitos de submissão](https://github.com/runelite/plugin-hub#submitting-a-plugin).

## Renderização

O 117 HD permanece responsável por desenhar a cena 3D. A extensão registra um passe de apresentação opcional na etapa anterior à interface do jogo.

- **117 HD** conserva os materiais, iluminação, sombras, ambientes e demais opções do projeto original.
- **HD Extended** realça os detalhes e os volumes da cena, espalha o brilho das regiões claras e calcula sombras de contato. Desativar o complemento retorna à apresentação convencional do 117 HD.

## Configurações e perfis

No Windows, execute `Iniciar-HD-Extended.bat` ou use o atalho **RuneLite DEV** configurado para esse arquivo. O perfil DEV inicial ativa **117 HD** e **HD Extended** juntos. Se o 117 HD estiver desligado, a extensão recusa a ativação. Ao desativá-lo, a extensão também é desligada. Para voltar, ligue os dois nessa ordem.

O painel ativo mostra **HD Extended v0.13.1**. Em **Language**, selecione **Português** para traduzir as opções e dicas do complemento. O padrão é **English**. O idioma fica salvo no perfil do RuneLite e pode ser alterado em **Idioma**. A tradução abrange o HD Extended. Os menus do RuneLite e do 117 HD continuam com o idioma próprio.

| English | Português | Ação |
| --- | --- | --- |
| Save | Salvar | Salva um perfil com nome em `Documentos/HD Extended`. |
| Load | Carregar | Abre a pasta dos perfis salvos para escolher um arquivo. |
| Export… | Exportar… | Salva em JSON no local escolhido. |
| Import… | Importar… | Valida o arquivo e pede confirmação antes de aplicar. |

Os perfis incluem os efeitos do HD Extended, o multiplicador, o filtro neural e ajustes gráficos do 117 HD como distância, texturas, sombras, iluminação e ambiente. Ficam de fora idioma, ativação da captura, inicialização automática, localização, opções técnicas, credenciais e outros plugins. A importação atualiza apenas as chaves presentes no arquivo. Para desfazer uma troca de perfil, salve os ajustes atuais antes de carregar outro.

## Resolução e qualidade

Abra **Resolution and quality → Preset** ou **Resolução e qualidade → Predefinição**. O modo inicial é **Personalizado** com os ajustes atuais. A escala inicial **117 HD** segue a resolução configurada no renderizador.

| Predefinição | Escala em cada eixo | Efeitos |
| --- | --- | --- |
| Desempenho | 67% | Menos efeitos e sem reflexos SSR |
| Equilibrado | 75% | Iluminação e reflexos moderados |
| Qualidade | 85% | Refração traçada e mais detalhes na água |
| Ultra | 100% | Resolução nativa e efeitos mais intensos |
| Personalizado | Livre | Ajustes manuais |

As quatro predefinições usam **Opti • FSR 1** e deixam o idioma, a captura, a geração de quadros e o 117 HD como estavam. Editar um dos parâmetros do conjunto muda a identificação para Personalizado. Salve um perfil com nome antes de experimentar para poder recuperá-lo depois.

Em **Escala**, escolha uma altura interna para a cena 3D. Os três exemplos usam janelas de jogo em 16:9.

| Opção | Entrada | Saída de referência |
| --- | --- | --- |
| 720p → 1080p | 1280 × 720 | 1920 × 1080 |
| 1080p → 2K | 1920 × 1080 | 2560 × 1440 |
| 2K → 4K | 2560 × 1440 | 3840 × 2160 |

Aqui 2K significa 1440p. A saída real acompanha a área do jogo, incluindo mudanças de janela e escala de tela. O painel mostra a entrada e a saída medidas no renderizador. As opções acima preservam a proporção e limitam a entrada à altura da área disponível. Uma janela menor que 4K continua no tamanho atual. **Nativa** usa 100%. **Personalizada** permite de 50% a 150%. Valores acima de 100% suavizam bordas por superamostragem e aumentam o custo de GPU. A interface continua separada da cena 3D.

Para comparar a reconstrução na mesma escala, use **Visualização → Comparar**. As duas metades usam a mesma resolução interna. Para avaliar uma mudança de escala, alterne com Nativa sem mover a câmera.

### Reconstrução neural e qualidade temporal (0.11.0)

**Neural Super Resolution** é uma rede espacial local treinada com pares de amostras em baixa resolução e valores subpixel de referência. Ela reconstrói a luminância das texturas existentes e usa os limites da vizinhança para reduzir halos. Na resolução nativa, usa a restauração local de luminância. O treinamento pode ser repetido com `python tools/train_super_resolution.py`.

**Antialiasing temporal** reprojeta a amostra anterior da cena pela profundidade e pelas matrizes de câmera. Rejeita cortes, superfícies diferentes, mudanças de cor, água e detalhes com contraste elevado. É um filtro temporal de dois quadros sem deslocamento de amostragem no renderizador original. Zero desliga. **Qualidade adaptativa 4K** reduz o orçamento de amostras de água distante, iluminação e atmosfera nas saídas de alta resolução. As predefinições incluem os dois controles.

A reconstrução preserva as texturas originais. As melhorias na água usam refração e reflexos traçados contra a profundidade visível, com filtragem limitada pelas descontinuidades da cena. Ray tracing completo da geometria do mapa e reconstrução de materiais PBR ausentes exigem dados que a integração de apresentação atual não disponibiliza.

### Exposição, iluminação noturna e saída HDR (0.12.0)

Em **Atmosfera e clima**, a **Exposição automática** mede luminância na GPU e ajusta a exposição gradualmente. A **Iluminação noturna** reforça a contribuição das regiões luminosas em ambientes escuros. Ambos os controles preservam a interface e podem ser zerados.

Em **Processamento externo → Saída SDR/HDR**, escolha **Padrão**, **SDR para HDR** ou **HDR para SDR**. Ative o processamento externo para usar a conversão, inclusive com Frame Generation desligado. A saída HDR usa scRGB FP16 e expande os realces SDR acima do branco de referência do Windows. A interface conserva esse branco sem expansão. A saída SDR converte captura HDR FP16 com uma curva de compressão de realces. Em um monitor cujo HDR esteja desativado no Windows, o modo HDR retorna para SDR e informa a indisponibilidade no painel. O complemento não altera a configuração HDR do sistema.

A rede de super-resolução usa duas camadas ocultas em qualidade normal e mantém a rede leve em qualidade adaptativa 4K. O treinamento da nova rede pode ser repetido com Python e NumPy, executando o script train_super_resolution_deep.py na pasta tools.

### Visibilidade e névoa

Em **Resolução e qualidade** (*Resolution and quality*), comece com estes valores e use **Comparar** para conferir o resultado à direita, com o 117 HD original à esquerda.

| Controle | Padrão | Efeito |
| --- | --- | --- |
| Visibilidade ao longe · Horizon clarity | 80% | Reduz a densidade da névoa de distância do 117 HD. |
| Névoa suave · Soft mist | 18% | Acrescenta uma camada gradual com a cor do horizonte. A névoa se move lentamente e fica mais leve em pontos elevados. |
| Início da névoa · Mist start | 28 | Distância horizontal em quadrados a partir da câmera. Aumente para manter mais terreno próximo nítido. |

Para manter a névoa original, zere **Visibilidade ao longe** e **Névoa suave**. A camada extra depende da profundidade da cena no renderizador moderno em perspectiva. Ela fica desativada debaixo d'água e em cenas com o céu original do jogo. O cliente e o 117 HD continuam responsáveis pelo alcance da interação, pela distância de visão e pelo carregamento de regiões. O complemento não amplia as áreas clicáveis.

### Atmosfera e clima

Os controles **Atmosphere and weather** incluem nuvens volumétricas (45%), iluminação cinematográfica (45%) e raios solares volumétricos (40%). Cada intensidade pode ser zerada e entra nos perfis gráficos.

Na versão 0.10.1 foram retiradas as experiências de vegetação procedural, relevo artificial e poças sobre o terreno, pois alteravam o desenho original do cenário. O complemento suaviza sombras de contato, contraste de textura e nitidez neural em detalhes isolados. Os modelos e materiais originais continuam sendo desenhados pelo 117 HD.

Perfis anteriores podem ser importados. As opções retiradas são ignoradas automaticamente, mantendo as demais configurações. A água natural, seus reflexos e ondas continuam disponíveis.

### Fogo e iluminação (0.13.0)

A seção **Fire and lighting** (*Fogo e iluminação*) complementa as fogueiras, tochas e outros fogos ambientais que o 117 HD já reconhece como luzes visíveis. O HD Extended lê posições, cores e intensidades existentes em tempo de renderização, sem alterar as luzes ou os modelos do 117 HD.

- **Luz do fogo** aumenta a iluminação quente na superfície próxima. **Sombras do fogo** reduz essa contribuição extra quando o raio encontra profundidade visível.
- **Brilho das chamas** realça apenas os pixels quentes próximos dos emissores. **Distorção térmica**, **Brasas e faíscas** e **Fumaça** são efeitos discretos no ar acima das chamas visíveis.
- **Reflexos do fogo** acrescenta realces especulares nas águas naturais próximas. A intensidade depende da direção de visão, das ondas e da posição da luz.

Os sete controles aceitam 0–100%, entram nos perfis gráficos e podem ser desligados individualmente. A iluminação dinâmica do 117 HD precisa estar ativa para que existam fontes disponíveis. O passe moderno com profundidade é necessário. Os raios de sombra usam geometria visível e a fumaça é uma aproximação visual; não há simulação de combustível ou mudança das chamas originais.

### FPS do jogo

Em **FPS do jogo → Modo de FPS** (*Game FPS → FPS mode*), escolha o comportamento da renderização antes da geração de quadros.

| Modo | Efeito |
| --- | --- |
| 117 HD | Padrão. Usa as preferências do 117 HD, inclusive a sincronização adaptativa se já estiver configurada. |
| Livre · Unlocked | Solicita FPS desbloqueado com V-Sync desligado e sem teto do renderizador. |
| V-Sync | Solicita sincronização com a atualização do monitor. |
| Limitado · Limited | Mostra **Limite de FPS** (*FPS limit*), de 1 a 999, com valor inicial de 120. |

O modo escolhido vale enquanto o HD Extended estiver ativo e preserva os valores salvos no 117 HD. Limites do driver, do sistema e de outros plugins ainda podem se aplicar. Com a geração de quadros ativa, o contador mostra a saída, que pode ultrapassar o limite do jogo. Por exemplo, com 60 FPS renderizados e geração 2×, a saída pode chegar a 120 FPS se a tela e o processamento acompanharem.

Os ajustes de névoa e FPS entram nos perfis gráficos salvos e exportados. Trocar a predefinição de qualidade preserva esses ajustes.

## Como comparar

Depois de encerrar a sessão atual, abra **RuneLite DEV** e procure **HD Extended** nas configurações. Mantenha o 117 HD ligado. As alterações passam a valer durante o jogo.

| Visualização | Resultado |
| --- | --- |
| Normal | Aplica os efeitos na cena inteira. |
| Comparar | À esquerda fica o 117 HD original. À direita ficam os efeitos do complemento. Uma linha verde marca a divisão. |

### Processamento externo

Use sempre o atalho existente **RuneLite DEV**. O plugin inicia e encerra o componente de vídeo em segundo plano, sem outro atalho, sem console adicional e sem injetar código ou DLLs no cliente. A instalação normal e o perfil HC permanecem separados. Mantenha esse fluxo nas próximas alterações do projeto.

Abra **HD Extended → Processamento externo → Ativar**. A primeira ativação é manual. Se deixar **Inicialização automática** ligada, o DEV lembra a escolha para a próxima abertura. A captura acompanha a janela do próprio DEV enquanto você joga, inclusive após Alt+Tab. Minimizar, ocultar a janela ou sair do jogo pausa a captura.

| Configuração | Função |
| --- | --- |
| Ativar | Liga ou desliga o processamento da janela. |
| Frame Generation | Desligado ou 2x a 8x. O padrão continua 4x adaptativo. |
| Multiplicador adaptativo | Usa a taxa de entrada e a frequência do monitor para calcular quantos quadros cabem. Desligar força o fator escolhido e pode aumentar o atraso. |
| Filtro neural | Aplica o filtro de luminância à cena, preservando os blocos identificados como interface. |
| Intensidade neural | Ajustável de 0 a 100%, com padrão de 65%. |
| Inicialização automática | Restaura o estado de Ativar nas próximas sessões. Desligue para começar com a captura desativada. |

O contador superior está sempre ligado com o complemento. Mostra apenas o FPS de saída quando há interpolação e o FPS do RuneLite nos demais casos.

#### Fluidez e proteção da interface

Na v0.8.3, o Frame Generation compara o deslocamento de blocos vizinhos para reduzir rastros na paisagem quando a câmera acompanha o personagem. Se não encontrar uma correspondência confiável, mantém aquele trecho do quadro mais recente. Isso pode reduzir a fluidez local em movimentos rápidos.

Para comparar, caminhe ao lado de uma cerca ou de árvores com **Frame Generation** em **4×** e repita o trajeto em **Desligado**. Mantenha o mesmo zoom e os demais ajustes, inclusive o filtro neural.

Desde a v0.8.0, o complemento preserva o quadro original nos blocos ocupados pela interface e fora da área de jogo. O modo adaptativo encurta uma sequência atrasada quando uma captura mais nova chega. Em cortes bruscos ou quando o movimento estimado não combina com a imagem, a saída prioriza o quadro recente. O modo fixo continua disponível para comparação.

Enquanto há apresentações, o painel mostra **Captura → saída**, o tempo médio desde a captura do Windows até o retorno de Present, e **Intervalo P95**, o tempo que 95% dos intervalos entre envios não ultrapassaram. Passe o mouse sobre as medidas para ver os quadros gerados e os intermediários pulados no período. Esses números excluem o tempo entre o clique e o início da captura e o atraso físico da tela.

Para avaliar em 240 Hz, experimente **Limitado → 60**, **4×** e **Multiplicador adaptativo**. Mantenha a mesma resolução e compare com o processamento desligado. Gire a câmera perto de uma ponte, abra o inventário e o menu de contexto e observe o minimapa e o chat. Uma cadência regular de 240 saídas por segundo equivale a cerca de 4,17 ms entre envios. O Windows, o driver e a cena podem limitar o resultado. A máscara é aproximada, por isso menus recém-abertos e textos em movimento ainda podem apresentar distorções.

O componente solicita [captura sem borda ao Windows](https://learn.microsoft.com/en-us/uwp/api/windows.graphics.capture.graphicscapturesession.isborderrequired?view=winrt-26100). Se o Windows negar acesso, o processamento externo é desativado. Outros programas ainda podem exigir o indicador na mesma janela. Para encerrar a captura, desmarque **External processing → Enable** ou **Processamento externo → Ativar**. A captura também para se a geração de quadros estiver desligada e o filtro estiver desligado ou em zero.

**Ctrl + Alt + F12** encerra o componente. Para voltar, selecione Ativar novamente. Consulte os [atalhos e detalhes do contador](external/README.md).

### Água e traçado de raios

Com o renderizador moderno do **117 HD** em perspectiva, abra **HD Extended → Água**. Os controles independentes preservam os valores de reflexo já salvos.

| Controle | Padrão | Efeito |
| --- | --- | --- |
| Água natural | 75% | Refrata a imagem do leito, atenua a luz conforme a profundidade, simula padrões de luz no fundo e brilho direcional na superfície. |
| Ondas | 45% | Combina quatro ondas em coordenadas do mapa para distorcer a refração e os reflexos. |
| Espuma | 40% | Forma manchas de espuma nos trechos rasos e junto às margens. Requer Água natural. |
| Traçar refração | Desligado | Segue o raio de luz desviado na superfície até o leito visível. Usa até 12 passos e 5 refinamentos. Desligado, o cálculo aproxima o fundo por um plano na profundidade medida. |
| Reflexos SSR | 45% | Traça raios de reflexão com até 40 passos e 7 refinamentos a partir da inclinação das ondas. |

A partir da v0.8.1, a espuma adicional exige um fundo raso visível. Um animal, uma pilastra ou outro objeto em água profunda deixa de gerar espuma só por interromper a superfície. Sem uma leitura válida do fundo, a espuma do 117 HD continua visível. Ao longe, as ondas mais finas perdem intensidade gradualmente. A busca dos reflexos ignora a água que reflete a própria superfície e preserva os reflexos curtos junto à margem.

Na v0.8.2, a intensidade da luz que atravessa a água depende da profundidade local. Quando um animal ou objeto esconde a amostra refratada do fundo, o complemento usa a cor do fundo visível no próprio pixel. Isso evita que uma faixa atrás do animal clareie quando a refração perde a amostra. O reflexo abaixo dele continua ativo.

Para conferir a correção, mantenha a câmera baixa e enquadre um animal nadando e a margem oposta. Em **Comparar**, observe se há um contorno ao alternar **Espuma** de 0% a 100%. Depois confira a margem em movimento com **Reflexos SSR** ligado e desligado. Para isolar o efeito da interpolação, faça a primeira comparação com o processamento externo desativado.

Teste primeiro em **Comparar**, com um rio atravessando o centro da tela. Zere **Reflexos SSR** para examinar a transparência e as ondas. Alterne **Traçar refração** perto de pedras submersas ou de uma margem inclinada. Para avaliar os reflexos, aumente o controle e abaixe a câmera até enquadrar a ponte e a água.

O renderizador guarda cor e profundidade antes de desenhar a primeira superfície de água. Onde não encontra leito válido, usa a cor do 117 HD como base. A máscara vem do tipo de material, sem selecionar pixels pela cor azul. Gelo sólido, sangue e piche ficam fora. Uma fonte modelada como textura comum pode ficar fora do efeito.

O traçado usa somente a geometria visível nas imagens de profundidade. Geometria oculta, fora da tela ou atrás da câmera pode faltar. Não há estrutura de aceleração 3D nem integração com os núcleos RT da RTX.

### Reconstrução

- **Padrão** mantém o filtro de escala do 117 HD.
- **Neural local** aplica uma rede pequena de luminância treinada com bordas e padrões sintéticos e limita a correção por pixel. Reduz a nitidez adicional para evitar contornos duplos. O arquivo `tools/train_detail.py` permite gerar os pesos com Python e NumPy. O jogo só precisa do shader.
- **Lanczos 2** usa 16 amostras e limita halos na ampliação. Para testar, defina **117 HD → Game resolution** abaixo de 100%. Em resolução nativa ou acima dela a opção mantém o filtro original.
- **Opti • FSR 1** usa os filtros de saída da AMD distribuídos no [código do OptiScaler](https://github.com/optiscaler/OptiScaler/tree/6ea5a3048cb2c4f5109f22cda924d27ef1162aa9/OptiScaler/shaders/output_scaling/fsr1). Abaixo de 100% em **117 HD → Game resolution**, o EASU reconstrói bordas durante a ampliação. Em 100% o RCAS ajusta a nitidez. A integração usa OpenGL 4.2. Se a GPU não compilar o filtro, a ampliação usa Lanczos 2 e a resolução nativa mantém o filtro original.

A interpolação de 2x a 8x é local e independente do DLSS. O [RTX40MFG-Unlock](https://github.com/cupkax/RTX40MFG-Unlock) exige Streamline DLSS Frame Generation. O [OptiScaler completo](https://github.com/optiscaler/OptiScaler) precisa de uma entrada temporal de DLSS, FSR 2 ou XeSS. O cliente atual não fornece essas interfaces. Nenhuma DLL desses projetos é instalada ou carregada.

### Outros efeitos de profundidade

Mantenha o renderizador moderno do 117 HD em perspectiva. Os efeitos usam a profundidade da cena antes de desenhar os menus.

- **GTAO (40%)** estima a oclusão pela visibilidade dos horizontes em quatro direções, com três amostras em cada lado. Reutiliza o ajuste de oclusão salvo na versão anterior.
- **Luz indireta (35%)** estima uma reflexão difusa de luz a partir das cores de superfícies vizinhas visíveis na tela (SSGI). Teste ao lado de uma parede colorida sobre piso claro.

Essas técnicas dependem da câmera. O reflexo pode sumir ao girar a visão ou se aproximar da borda da tela. A luz indireta usa a cor final como aproximação e não tem acesso à iluminação fora da tela.

**Nitidez (40%)** realça detalhes finos. **Relevo local (55%)** destaca o contraste entre áreas vizinhas. **Brilho difuso (25%)** espalha o brilho das regiões claras. O perfil preserva os valores já salvos.

Para medir o custo, use Normal na mesma posição e altere uma opção por vez. Com Relevo local e Brilho difuso em zero, a extensão pula a geração dos níveis reduzidos da imagem. Zere GTAO, Luz indireta, Água natural, Reflexos SSR e Névoa suave para evitar copiar a profundidade. Com esses cinco controles, Nitidez, Relevo local e Brilho difuso em zero, Reconstrução em Padrão, Processamento externo desligado e Visualização em Normal, volta a apresentação original do 117 HD.

O arquivo `hd-extended.log` registra `HD Extended presented` após o primeiro desenho bem-sucedido e quando os parâmetros mudam. O campo `depth=true` confirma o uso da profundidade para as sombras.

O plugin 117 HD publicado atualmente precisa receber uma pequena integração para expor essa etapa a extensões. O cliente de teste registra uma revisão local do código do 117 HD com essa integração, junto ao HD Extended.

## Teste no Windows

O atalho **RuneLite DEV** executa `Iniciar-HD-Extended-Jagex.bat`. Ele prioriza o arquivo de sessão do perfil DEV e, se estiver ausente, vazio ou ilegível, tenta o arquivo do RuneLite normal. Sem arquivo disponível, o cliente abre o painel **Jagex Accounts**. Use **Add Jagex Account** para entrar. A existência do arquivo não garante que a sessão esteja válida.

Para abrir o painel diretamente, inclusive quando uma sessão salva falhar, execute `Iniciar-HD-Extended.bat`. Esse caminho usa apenas o perfil de desenvolvimento.

O perfil de teste reside em `build/dev-home` desta versão. Na primeira preparação, `importNormalPlugins` importa a seleção de plugins e seus estados de ativação do perfil normal ativo, os JARs disponíveis no cache de plugins e as configurações do 117 HD. O cliente consulta o Plugin Hub para obter os JARs faltantes que estiverem disponíveis.

## Compilação

```powershell
.\gradlew.bat --no-daemon --max-workers=1 jar bridgeJar
```

São gerados dois componentes em `build/libs`:

- `hd-extended-0.13.1.jar`, contendo apenas o complemento e seus shaders.
- `117hd-bridge-0.13.1.jar`, contendo o renderizador 117 HD e a integração de apresentação.

O inicializador de desenvolvimento carrega ambos na mesma sessão. Estes JARs locais ainda dependem da integração proposta para funcionar com o Plugin Hub.

## Teste gráfico isolado no Windows

Execute `.\gradlew.bat --max-workers=1 checkPresentationGpu` para rodar o passe real de OpenGL em uma janela invisível com uma imagem de teste, um degrau de profundidade, uma parede vermelha e uma superfície de água simulada. A tarefa verifica as sombras, a transferência de cor, a absorção em duas profundidades, ondas e espuma sem reflexos, a refração, a preservação de áreas secas, os filtros de reconstrução, a divisão da tela e o retorno ao 117 HD com tudo desativado. A interpolação externa tem [teste separado](external/README.md). Não inicia o jogo. O teste pode receber uma imagem local com pelo menos 768 × 512 pixels pelo argumento `-PsceneImage=C:\caminho\cena.png`.

As imagens ficam em `build/gpu-check`. O arquivo `before-after.png` repete o mesmo recorte antes e depois dos efeitos de cor. Uma captura salva já pode conter a interface. Dentro do cliente, o passe é aplicado antes de desenhar a interface.

## Créditos e licença

O renderizador é baseado no [117 HD](https://github.com/117HD/RLHD), originalmente criado por [117](https://twitter.com/117scape), commit `e4c44cfc58ab405b45e66e1122cc669883e0cc7e`. Mantém a licença BSD 2-Clause e os avisos de copyright. Os ativos de terceiros possuem seus próprios termos, documentados em `src/main/resources/rs117/hd/scene/textures/000_licenses.txt`.

Os arquivos `ffx_a.h` e `ffx_fsr1.h` em `src/main/resources/hdextended/fsr1` vêm do [diretório FSR 1 do OptiScaler](https://github.com/optiscaler/OptiScaler/tree/6ea5a3048cb2c4f5109f22cda924d27ef1162aa9/OptiScaler/shaders/output_scaling/fsr1), revisão `6ea5a3048cb2c4f5109f22cda924d27ef1162aa9`. Os avisos MIT da AMD e de Michal Drobot permanecem nos cabeçalhos.
