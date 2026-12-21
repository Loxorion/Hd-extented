# HD Extended 0.2.1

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
| Só oclusão | Exibe a máscara de sombras em tons de cinza. Com oclusão zerada ou sem profundidade, volta à cena original. |

**Nitidez** realça detalhes finos. **Relevo local** destaca o contraste entre áreas vizinhas em duas escalas, sem alterar a geometria. **Brilho difuso** espalha a luz das regiões claras. **Oclusão** escurece encontros entre superfícies próximas e exige o renderizador moderno em perspectiva. Os valores iniciais são 40%, 55%, 25% e 40%, respectivamente. O perfil preserva os valores já salvos.

Para medir o custo, use Normal na mesma posição e altere uma opção por vez. Com Relevo local e Brilho difuso em zero, a extensão pula a geração dos níveis reduzidos da imagem. Zerar a Oclusão evita copiar a profundidade. Com os quatro controles em zero, Normal usa o caminho original do 117 HD.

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

- `hd-extended-0.2.1.jar`, contendo apenas o complemento e seus shaders.
- `117hd-bridge-0.2.1.jar`, contendo o renderizador 117 HD e a integração de apresentação.

O inicializador de desenvolvimento carrega ambos na mesma sessão. Estes JARs locais ainda dependem da integração proposta para funcionar com o Plugin Hub.

## Teste gráfico isolado no Windows

Execute `.\gradlew.bat --max-workers=1 checkPresentationGpu` para rodar o passe real de OpenGL em uma janela invisível com uma imagem de teste e um degrau de profundidade simulado. A tarefa verifica os efeitos, a divisão da tela e o retorno ao 117 HD com tudo desativado. Não inicia o jogo. O teste pode receber uma imagem local com pelo menos 768 × 512 pixels pelo argumento `-PsceneImage=C:\caminho\cena.png`.

As imagens ficam em `build/gpu-check`. O arquivo `before-after.png` repete o mesmo recorte antes e depois dos efeitos de cor. Uma captura salva já pode conter a interface. Dentro do cliente, o passe é aplicado antes de desenhar a interface.

## Créditos e licença

O renderizador é baseado no [117 HD](https://github.com/117HD/RLHD), originalmente criado por [117](https://twitter.com/117scape), commit `e4c44cfc58ab405b45e66e1122cc669883e0cc7e`. Mantém a licença BSD 2-Clause e os avisos de copyright. Os ativos de terceiros possuem seus próprios termos, documentados em `src/main/resources/rs117/hd/scene/textures/000_licenses.txt`.

O desenvolvimento da integração temporal e de backends Vulkan será feito sobre os dados da cena do 117 HD, com o mesmo princípio de um complemento independente.
