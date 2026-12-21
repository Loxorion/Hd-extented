# HD Extended Externo

Aplicativo independente para Windows 11 x64. Use o RuneLite normal pelo Jagex Launcher. O aplicativo não instala plugins, não abre o processo do jogo, não lê a memória dele e não altera sua instalação, seu perfil ou sua configuração de vídeo. Ele executa os shaders em um dispositivo Direct3D 11 próprio e apresenta uma segunda janela sobre o RuneLite. Não rode a geração do plugin DEV ao mesmo tempo.

## Primeira execução

1. Abra **HD Extended Externo**. Deixe o console aberto. Ele aguarda o atalho sem iniciar uma captura.
2. Abra o RuneLite normalmente e entre no jogo. Deixe a janela ativa, sem minimizar.
3. Pressione **Ctrl + Alt + F8**. O Windows pode sinalizar a captura com uma borda. O canto superior esquerdo mostra os contadores após o primeiro segundo.
4. Para medir o resultado, gire a câmera e compare a saída com a entrada. Use o limite 1x como referência.

| Tecla com Ctrl + Alt | Ação |
| --- | --- |
| F8 | Inicia ou termina a captura da janela ativa do RuneLite. |
| F9 | Alterna entre os limites 4x, 2x e 1x. |
| F10 | Alterna o filtro neural local de luminância. Começa desligado. |
| F11 | Oculta ou mostra os contadores. |
| F12 | Encerra a ferramenta e remove a sobreposição. |

Trocar de janela encerra a captura. Após Alt+Tab ou mudança de tamanho, volte ao jogo e pressione Ctrl + Alt + F8 para retomar. Se houver falha, consulte a mensagem no console. Para encerrar também é possível fechar o console.

## Como interpretar

- **Entrada** conta imagens recebidas do Windows por segundo. Pode diferir dos FPS do jogo.
- **Saída** conta apresentações enviadas pela ferramenta por segundo. **Gerados** é a parte desse total que veio da interpolação. O contador interno do RuneLite não inclui a sobreposição.
- O limite 4x admite até três imagens intermediárias por par. O aplicativo adapta a quantidade à frequência do monitor e ao intervalo entre capturas. A 239 Hz e 150 imagens por segundo de entrada, o teto é de aproximadamente 1,59x. Com a tela já saturada, Gerados pode ficar em zero. Os contadores não medem a frequência física exibida pelo painel.
- A ferramenta usa duas imagens consecutivas, estima movimento em seis escalas e reduz a interpolação quando o movimento é incerto. Como inclui a interface, pode distorcer textos, menus e objetos rápidos. A espera pelo segundo quadro acrescenta latência. Para jogar com a menor latência, pare a captura.
- O filtro neural local opcional vem do modelo de luminância do projeto. Não há DLSS 5, MFG da NVIDIA ou OptiScaler na ferramenta. Ela não recebe geometria, profundidade ou vetores de movimento do RuneLite.
- A [captura por janela do Windows](https://learn.microsoft.com/en-us/windows/win32/api/windows.graphics.capture.interop/nf-windows-graphics-capture-interop-igraphicscaptureiteminterop-createforwindow) aceita apenas a janela Java ativa identificada como RuneLite. As imagens ficam na GPU durante o uso. A ferramenta não grava, transmite ou envia imagens para um servidor. A sobreposição deixa passar os cliques.

## Compilar e testar

Para compilar, use MSVC x64 com C++20, Windows SDK 10.0.26100, C++/WinRT e fxc. Execute a partir da raiz do projeto.

```powershell
.\external\build.cmd
.\external\bin\HD-Extended-Externo.exe --test
```

O executável incorpora os shaders e precisa apenas dos componentes do Windows e do driver gráfico. O teste usa janelas próprias em segundo plano, mede o erro contra um deslocamento conhecido, confere o filtro neural e compara por leitura de pixels os quatro quadros apresentados pelo compositor do Windows. Não inicia o jogo nem usa uma conta. A validação sintética não mede latência, compatibilidade ou ganho de FPS dentro do RuneLite.
