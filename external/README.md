# Processamento externo do HD Extended

Use **RuneLite DEV → HD Extended → Processamento externo**. Não é preciso abrir outro aplicativo. O componente é um processo auxiliar sem console nem atalho. Ele usa a captura por janela do Windows, seu próprio dispositivo Direct3D 11 e uma sobreposição que deixa os cliques passarem. Não injeta DLLs, não usa a memória do jogo e não altera a instalação do RuneLite.

## Controles

Ative o recurso no painel do plugin. Os atalhos ficam disponíveis após o componente iniciar. Para evitar capturar outra conta, a janela precisa pertencer à instância do DEV que abriu o canal privado. Só há captura durante o jogo e com foco. Ao voltar de Alt+Tab, o processamento retoma se a opção continuar ativa.

| Tecla com Ctrl + Alt | Ação |
| --- | --- |
| F8 | Ativa ou pausa a captura quando o componente está em execução. |
| F9 | Alterna o limite entre 4x, 3x, 2x e desligado. |
| F10 | Alterna o filtro neural local. |
| F11 | Alterna o contador de FPS de saída. |
| F12 | Encerra o componente e desmarca Ativar. |

O plugin inicia o componente na primeira ativação durante o jogo. Desmarcar Ativar libera a captura e os recursos gráficos. O processo fica em espera para que o atalho F8 permita retomar. Desligar o plugin, fechar o DEV ou pressionar Ctrl + Alt + F12 encerra o componente.

## Como interpretar

- O número amarelo no canto superior direito mostra as apresentações por segundo aceitas pela saída, incluindo os quadros interpolados. É uma medição de aproximadamente um segundo. O valor não representa a frequência física do painel.
- Quando há quadros gerados e **Show output FPS** está ligado, a extensão substitui temporariamente a exibição de FPS do **FPS Control** no mesmo lugar. O limite de FPS e o ping continuam independentes. Ao parar a interpolação ou perder a captura, volta o contador original se ele estava ativo.
- O Windows sinaliza a captura com uma borda colorida. A captura fica desligada quando a geração está desativada e o filtro neural não produz efeito.
- O limite 4x admite até três imagens intermediárias por par. Com o modo adaptativo ligado, a quantidade depende da frequência do monitor e do intervalo entre capturas. A 239 Hz e 150 imagens por segundo de entrada, o teto é de aproximadamente 1,59x. Quando a tela já está saturada, o modo adaptativo pode ficar sem quadros intermediários.
- A ferramenta usa duas imagens consecutivas, estima movimento em seis escalas e reduz a interpolação quando o movimento é incerto. Como inclui a interface, pode distorcer textos, menus e objetos rápidos. A espera pelo segundo quadro acrescenta latência. Para jogar com a menor latência, pare a captura.
- O filtro neural local opcional vem do modelo de luminância do projeto. Não há DLSS 5, MFG da NVIDIA ou OptiScaler na ferramenta. Ela não recebe geometria, profundidade ou vetores de movimento do RuneLite.
- A [captura por janela do Windows](https://learn.microsoft.com/en-us/windows/win32/api/windows.graphics.capture.interop/nf-windows-graphics-capture-interop-igraphicscaptureiteminterop-createforwindow) aceita apenas a janela Java ativa identificada como RuneLite. As imagens ficam na GPU durante o uso. A ferramenta não grava, transmite ou envia imagens para um servidor. A sobreposição deixa passar os cliques.

## Desenvolvimento e teste isolado

Para compilar, use MSVC x64 com C++20, Windows SDK 10.0.26100, C++/WinRT e fxc. O Gradle compila o auxiliar na tarefa buildDisplay antes de executar o DEV no Windows. Para testar a partir da raiz do projeto sem abrir o jogo, use os comandos abaixo.

```powershell
.\gradlew.bat --offline --max-workers=1 test --tests hdextended.ExternalControllerTest
$exe = (Resolve-Path .\external\bin\HD-Extended-0.7.0.exe).Path
$teste = Start-Process -FilePath $exe -ArgumentList '--test' -WindowStyle Hidden -Wait -PassThru -RedirectStandardOutput .\build\display-check.log
Get-Content .\build\display-check.log
$teste.ExitCode
```

O executável incorpora os shaders e precisa apenas dos componentes do Windows e do driver gráfico. O teste usa janelas próprias em segundo plano, mede o erro contra um deslocamento conhecido, confere o filtro neural e compara por leitura de pixels os quatro quadros apresentados pelo compositor do Windows. Não inicia o jogo nem usa uma conta. A validação sintética não mede latência, compatibilidade ou ganho de FPS dentro do RuneLite.
