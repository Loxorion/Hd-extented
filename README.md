# HD Extended 0.5.0

Complemento experimental para o 117 HD. Os dois plugins têm configurações independentes no RuneLite.

## Renderização

O 117 HD permanece responsável por desenhar a cena 3D. A extensão registra um passe de apresentação opcional na etapa anterior à interface do jogo.

- **117 HD** conserva os materiais, iluminação, sombras, ambientes e demais opções do projeto original.
- **HD Extended** realça os detalhes e os volumes da cena, espalha o brilho das regiões claras e calcula sombras de contato. Desativar o complemento retorna à apresentação convencional do 117 HD.

## Como comparar

Depois de encerrar a sessão atual, abra **RuneLite DEV** e procure **HD Extended** nas configurações. Mantenha o 117 HD ligado. As alterações passam a valer durante o jogo.

| Visualização | Resultado |
| --- | --- |
| Normal | Aplica os efeitos na cena inteira. |
| Comparar | À esquerda fica o 117 HD original. À direita ficam os efeitos do complemento. Uma linha verde marca a divisão. |
| Diferença | Mostra a variação absoluta de cada canal de cor ampliada em 5 vezes. Preto indica que a cor não mudou. |
| GTAO | Mostra o escurecimento de contato em tons de cinza. |
| Luz indireta | Isola as cores que as superfícies próximas refletem. Preto indica ausência de contribuição. |
| Reflexos | Isola os reflexos encontrados na água. O restante da imagem fica preto. |
| Água | Mostra a superfície tratada sobre fundo preto, mesmo com Reflexos SSR em zero se Água natural estiver ligada. |

### Água e traçado de raios

Com o renderizador moderno do **117 HD** em perspectiva, abra **HD Extended → Água**. Os controles independentes preservam os valores de reflexo já salvos.

| Controle | Padrão | Efeito |
| --- | --- | --- |
| Água natural | 75% | Refrata a imagem do leito, atenua a luz conforme a profundidade, simula padrões de luz no fundo e brilho direcional na superfície. |
| Ondas | 45% | Combina quatro ondas em coordenadas do mapa para distorcer a refração e os reflexos. |
| Espuma | 40% | Forma manchas de espuma nos trechos rasos e junto às margens. Requer Água natural. |
| Traçar refração | Desligado | Segue o raio de luz desviado na superfície até o leito visível. Usa até 12 passos e 5 refinamentos. Desligado, o cálculo aproxima o fundo por um plano na profundidade medida. |
| Reflexos SSR | 45% | Traça raios de reflexão com até 40 passos e 7 refinamentos a partir da inclinação das ondas. |

Teste primeiro em **Comparar**, com um rio atravessando o centro da tela. Zere **Reflexos SSR** para examinar a transparência e as ondas. Alterne **Traçar refração** perto de pedras submersas ou de uma margem inclinada. Para avaliar os reflexos, aumente o controle e abaixe a câmera até enquadrar a ponte e a água.

O renderizador guarda cor e profundidade antes de desenhar a primeira superfície de água. Onde não encontra leito válido, usa a cor do 117 HD como base. A máscara vem do tipo de material, sem selecionar pixels pela cor azul. Gelo sólido, sangue e piche ficam fora. Uma fonte modelada como textura comum pode não aparecer em **Visualização → Água**.

O traçado usa somente a geometria visível nas imagens de profundidade. Geometria oculta, fora da tela ou atrás da câmera pode faltar. Não há estrutura de aceleração 3D nem integração com os núcleos RT da RTX.

### Reconstrução

- **Padrão** mantém o filtro de escala do 117 HD.
- **Neural local** aplica uma rede pequena de luminância treinada com bordas e padrões sintéticos e limita a correção por pixel. Reduz a nitidez adicional para evitar contornos duplos. O arquivo `tools/train_detail.py` permite gerar os pesos com Python e NumPy. O jogo só precisa do shader.
- **Lanczos 2** usa 16 amostras e limita halos na ampliação. Para testar, defina **117 HD → Game resolution** abaixo de 100%. Em resolução nativa ou acima dela a opção mantém o filtro original.
- **Opti • FSR 1** usa os filtros de saída da AMD distribuídos no [código do OptiScaler](https://github.com/optiscaler/OptiScaler/tree/6ea5a3048cb2c4f5109f22cda924d27ef1162aa9/OptiScaler/shaders/output_scaling/fsr1). Abaixo de 100% em **117 HD → Game resolution**, o EASU reconstrói bordas durante a ampliação. Em 100% o RCAS ajusta a nitidez. A integração usa OpenGL 4.2. Se a GPU não compilar o filtro, a ampliação usa Lanczos 2 e a resolução nativa mantém o filtro original.

### MFG local experimental

Em **RuneLite DEV**, mantenha o 117 HD com renderizador moderno em perspectiva e selecione **HD Extended → Visualização → Normal**. Escolha **MFG local → 2x local** ou **4x local**. A reconstrução é independente e pode ser usada junto com a geração. Para testar a ampliação, experimente **Opti • FSR 1** com **Game resolution** em 75%. Para voltar à configuração inicial, escolha **Desligado**, **Padrão** e restaure a resolução anterior.

O primeiro quadro preenche o histórico. Entre dois quadros reais, a opção 2x apresenta um intermediário e a opção 4x apresenta três. O plugin usa a profundidade da cena e as matrizes de câmera para estimar o deslocamento, depois busca correspondências de luminância para ajustar movimentos locais. A interface é desenhada novamente em cada imagem. O histórico exclui a interface e os quadros sintéticos. Mudanças de região, interrupções longas, alguns saltos de câmera, redimensionamento e troca de multiplicador reiniciam a sequência.

A janela deve estar em foco. A interpolação pausa durante as comparações, sem uma cena nova, com os temporizadores detalhados do 117 HD ou sem sincronização vertical disponível. O plugin solicita VSync temporário e restaura o intervalo anterior quando a interpolação é desativada. A opção vem desligada.

**O multiplicador conta apresentações por quadro real.** A mesma thread envia os quadros, portanto a espera pelo monitor pode reduzir o ritmo do jogo e aumentar a latência. Por exemplo, a 240 Hz, 4x com VSync permite no máximo cerca de 60 quadros reais por segundo. Movimentos rápidos e objetos que surgem por trás de outros podem produzir rastros. Para priorizar resposta aos comandos, use **Desligado**.

No log de desenvolvimento, `localFactor=4` indica que a geração foi preparada. Em nível DEBUG, `intermediate swaps` registra as trocas intermediárias realizadas a cada 120 quadros reais contínuos. O contador de FPS do cliente pode mostrar só os quadros reais. Os números de trocas não medem quantas imagens o monitor exibiu.

O 4x é local e independente do DLSS. O [RTX40MFG-Unlock](https://github.com/cupkax/RTX40MFG-Unlock) exige Streamline DLSS Frame Generation. O [OptiScaler completo](https://github.com/optiscaler/OptiScaler) precisa de uma entrada temporal de DLSS, FSR 2 ou XeSS. O cliente atual não fornece essas interfaces. Nenhuma DLL desses projetos é instalada ou carregada.

### Outros efeitos de profundidade

Mantenha o renderizador moderno do 117 HD em perspectiva. Os efeitos usam a profundidade da cena antes de desenhar os menus. Se o efeito isolado estiver zerado ou indisponível, a cena original volta a aparecer.

- **GTAO (40%)** estima a oclusão pela visibilidade dos horizontes em quatro direções, com três amostras em cada lado. Reutiliza o ajuste de oclusão salvo na versão anterior.
- **Luz indireta (35%)** estima uma reflexão difusa de luz a partir das cores de superfícies vizinhas visíveis na tela (SSGI). Teste ao lado de uma parede colorida sobre piso claro.

Essas técnicas dependem da câmera. O reflexo pode sumir ao girar a visão ou se aproximar da borda da tela. A luz indireta usa a cor final como aproximação e não tem acesso à iluminação fora da tela.

**Nitidez (40%)** realça detalhes finos. **Relevo local (55%)** destaca o contraste entre áreas vizinhas. **Brilho difuso (25%)** espalha o brilho das regiões claras. O perfil preserva os valores já salvos.

Para medir o custo, use Normal na mesma posição e altere uma opção por vez. Com Relevo local e Brilho difuso em zero, a extensão pula a geração dos níveis reduzidos da imagem. Zere GTAO, Luz indireta, Água natural e Reflexos SSR para evitar copiar a profundidade. Com esses quatro controles, Nitidez, Relevo local e Brilho difuso em zero, Reconstrução em Padrão, MFG local desligado e Visualização em Normal, volta a apresentação original do 117 HD.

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

- `hd-extended-0.5.0.jar`, contendo apenas o complemento e seus shaders.
- `117hd-bridge-0.5.0.jar`, contendo o renderizador 117 HD e a integração de apresentação.

O inicializador de desenvolvimento carrega ambos na mesma sessão. Estes JARs locais ainda dependem da integração proposta para funcionar com o Plugin Hub.

## Teste gráfico isolado no Windows

Execute `.\gradlew.bat --max-workers=1 checkPresentationGpu` para rodar o passe real de OpenGL em uma janela invisível com uma imagem de teste, um degrau de profundidade, uma parede vermelha e uma superfície de água simulada. A tarefa verifica as sombras, a transferência de cor, a absorção em duas profundidades, ondas e espuma sem reflexos, a refração, a preservação de áreas secas, os filtros de reconstrução, a divisão da tela e o retorno ao 117 HD com tudo desativado. Também verifica deslocamentos intermediários numa janela WGL com dois buffers, reinício de histórico, integridade do quadro real e a combinação de FSR 1, água e 4x. Não inicia o jogo. O teste pode receber uma imagem local com pelo menos 768 × 512 pixels pelo argumento `-PsceneImage=C:\caminho\cena.png`.

As imagens ficam em `build/gpu-check`. O arquivo `before-after.png` repete o mesmo recorte antes e depois dos efeitos de cor. Uma captura salva já pode conter a interface. Dentro do cliente, o passe é aplicado antes de desenhar a interface.

## Créditos e licença

O renderizador é baseado no [117 HD](https://github.com/117HD/RLHD), originalmente criado por [117](https://twitter.com/117scape), commit `e4c44cfc58ab405b45e66e1122cc669883e0cc7e`. Mantém a licença BSD 2-Clause e os avisos de copyright. Os ativos de terceiros possuem seus próprios termos, documentados em `src/main/resources/rs117/hd/scene/textures/000_licenses.txt`.

Os arquivos `ffx_a.h` e `ffx_fsr1.h` em `src/main/resources/hdextended/fsr1` vêm do [diretório FSR 1 do OptiScaler](https://github.com/optiscaler/OptiScaler/tree/6ea5a3048cb2c4f5109f22cda924d27ef1162aa9/OptiScaler/shaders/output_scaling/fsr1), revisão `6ea5a3048cb2c4f5109f22cda924d27ef1162aa9`. Os avisos MIT da AMD e de Michal Drobot permanecem nos cabeçalhos.
