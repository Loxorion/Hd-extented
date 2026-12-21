# Processamento externo do 117hd Extended

Use **RuneLite DEV → 117hd Extended → Processamento externo**. Não é preciso abrir outro aplicativo. O componente é um processo auxiliar sem console nem atalho. Ele usa a captura por janela do Windows, seu próprio dispositivo Direct3D 11 e uma sobreposição que deixa os cliques passarem. Não injeta DLLs, não usa a memória do jogo e não altera a instalação do RuneLite.

## Controles

Ative o recurso no painel do plugin. Os atalhos ficam disponíveis após o componente iniciar. Para evitar capturar outra conta, a janela precisa pertencer à instância do DEV que abriu o canal privado. Com o personagem conectado, Alt+Tab mantém o processamento na janela do DEV. A superfície acompanha a posição do jogo e fica atrás dos outros aplicativos que o cobrem. Minimizar ou ocultar essa janela pausa a captura. O RuneLite pode limitar os quadros fornecidos em segundo plano.

| Tecla com Ctrl + Alt | Ação |
| --- | --- |
| F8 | Ativa ou pausa a captura quando o componente está em execução. |
| F9 | Percorre os fatores de 8x até 2x e desligado. |
| F10 | Alterna o filtro neural local. |
| F12 | Encerra o componente e desmarca Ativar. |

F8 a F10 funcionam com foco no DEV. F12 também encerra em segundo plano. O plugin inicia o componente na primeira ativação durante o jogo. Desmarcar Ativar libera a captura e os recursos gráficos. O processo fica em espera para que o atalho F8 permita retomar. Desligar o plugin, fechar o DEV ou pressionar Ctrl + Alt + F12 encerra o componente.

## Como interpretar

- O número amarelo no canto superior direito mostra as apresentações por segundo aceitas pela saída, incluindo os quadros interpolados. É uma medição de aproximadamente um segundo. O valor não representa a frequência física do painel.
- O 117hd Extended usa um único contador enquanto está ativo. Mostra o FPS de saída com interpolação e o do RuneLite caso contrário. Ao desligar o plugin, o contador anterior é restaurado. O limite de FPS e o ping continuam independentes.
- O Windows precisa autorizar a captura sem borda. Sem essa permissão, a saída externa é desativada. O plugin não altera políticas nem permissões do computador.
- O limite 8x admite até sete imagens intermediárias por intervalo. O modo adaptativo considera a frequência do monitor e o ritmo das capturas. Em 240 Hz, 30 FPS de entrada permitem até 8x, 40 permitem até 6x e 60 permitem até 4x. O multiplicador fixo pode aumentar a latência e descartar entradas mais recentes quando a saída está saturada.
- A ferramenta estima movimento entre duas imagens consecutivas em seis escalas, nos dois sentidos a partir da v0.11.0. A correspondência inversa confiável ajuda a rejeitar trajetos inconsistentes nas oclusões. Desde a v0.8.3, compara os deslocamentos dos blocos vizinhos em duas escalas e verifica a cor e a luminância ao redor de cada ponto. O quadro anterior serve para confirmar a correspondência. A cor e o detalhe vêm do quadro mais recente, na posição corrigida quando a estimativa é confiável ou na posição original em caso de dúvida.
- Uma grade de 128 × 80 blocos marca áreas ocupadas pela interface. O plugin usa apenas a transparência da camada de interface para calcular um bit por bloco, no máximo 20 vezes por segundo. O auxiliar recebe a grade e os limites da área de jogo pelo canal privado. A interpolação e o filtro neural preservam os blocos marcados. A atualização pode atrasar em menus recém-abertos e incluir pequenas áreas da cena ao redor de textos. A espera pelo segundo quadro acrescenta latência. Para jogar com a menor latência, pare a captura.
- O filtro neural local opcional vem do modelo de luminância do projeto. Não há DLSS 5, MFG da NVIDIA ou OptiScaler na ferramenta. Ela não recebe geometria, profundidade ou vetores de movimento do RuneLite.
- A [captura por janela do Windows](https://learn.microsoft.com/en-us/windows/win32/api/windows.graphics.capture.interop/nf-windows-graphics-capture-interop-igraphicscaptureiteminterop-createforwindow) aceita apenas a janela Java ativa identificada como RuneLite. As imagens ficam na GPU durante o uso. A ferramenta não grava, transmite ou envia imagens para um servidor. A sobreposição deixa passar os cliques.

## Medição

O painel recebe um resumo por segundo. O tempo de captura até o retorno de Present usa a mesma base de tempo de alta resolução do [Windows Graphics Capture](https://learn.microsoft.com/en-us/windows/uwp/audio-video-camera/screen-capture). O intervalo P95 mede a regularidade dos envios aceitos. Os dois indicadores expiram ao pausar. O contador de FPS no jogo continua único.

O teste isolado compara pixels protegidos no Direct3D, verifica um corte brusco, o modo adaptativo, a composição de quadros e a janela sem foco. O teste de deslocamento da câmera simula quatro trajetos com o filtro desligado e a 65%. Compara três posições intermediárias por trajeto com a paisagem esperada, mede rastros escuros em áreas recém-reveladas e verifica se o centro do primeiro plano continua imóvel.

A medição 4K usa 24 lotes de aquecimento e até 21 lotes válidos por opção de filtro, alternando os modos. Cada lote inclui uma atualização de mipmaps, cálculo de movimento e quatro saídas fora da tela. Os tempos da GPU excluem captura, renderização do jogo, sincronização com o monitor e apresentação. Os tempos da janela sintética em segundo plano são uma verificação separada em 256 × 160.

## Conversão de cor (0.12.0)

O modo HDR usa uma superfície de composição scRGB em FP16 quando o Windows informa HDR ativo no monitor. O modo SDR captura HDR em FP16 e aplica uma curva de compressão antes de alimentar o fluxo SDR existente. Em tela SDR o modo HDR retorna para SDR. A interface usa o branco SDR do monitor, preservando a legibilidade. O estado efetivo é informado no painel. Nenhuma alteração de sistema é realizada.

## Desenvolvimento e teste isolado

Para compilar, use MSVC x64 com C++20, Windows SDK 10.0.26100, C++/WinRT e fxc. O Gradle compila o auxiliar na tarefa buildDisplay antes de executar o DEV no Windows. Para testar a partir da raiz do projeto sem abrir o jogo, use os comandos abaixo.

```powershell
.\gradlew.bat --offline --max-workers=1 test --tests hdextended.ExternalControllerTest
$exe = (Resolve-Path .\external\bin\HD-Extended-0.13.1.exe).Path
$teste = Start-Process -FilePath $exe -ArgumentList '--test' -WindowStyle Hidden -Wait -PassThru -RedirectStandardOutput .\build\display-check.log
Get-Content .\build\display-check.log
$teste.ExitCode
```

O executável incorpora os shaders e precisa apenas dos componentes do Windows e do driver gráfico. O teste usa janelas próprias em segundo plano, mede o erro contra um deslocamento conhecido, confere o filtro neural e compara por leitura de pixels as sequências de 4x, 6x e 8x apresentadas pelo compositor do Windows. Também testa a captura sem borda em segundo plano e a ordem das janelas. Não inicia o jogo nem usa uma conta. A validação sintética não mede latência, compatibilidade ou ganho de FPS dentro do RuneLite.
