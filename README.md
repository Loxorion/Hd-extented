# HD Extended 0.2.0

Complemento experimental para o 117 HD. Os dois plugins têm configurações independentes no RuneLite.

## Renderização

O 117 HD permanece responsável por desenhar a cena 3D. A extensão registra um passe de apresentação opcional na etapa anterior à interface do jogo.

- **117 HD** conserva os materiais, iluminação, sombras, ambientes e demais opções do projeto original.
- **HD Extended** oferece apenas a nitidez adaptativa e a oclusão ambiente experimental por profundidade. Desativar o complemento retorna ao passe de apresentação convencional do 117 HD.

O plugin 117 HD publicado atualmente precisa receber uma pequena integração para expor essa etapa a extensões. O cliente de teste registra uma revisão local do código do 117 HD com essa integração, junto ao HD Extended.

## Teste no Windows

Após finalizar a sessão em outro cliente, abra `Iniciar-HD-Extended-Jagex.bat` para usar a sessão Jagex existente, ou `Iniciar-HD-Extended.bat` para o fluxo oficial **Jagex Accounts**.

O perfil de teste reside em `build/dev-home` desta versão. Na primeira preparação, `importNormalPlugins` importa a seleção de plugins e seus estados de ativação do perfil normal ativo, os JARs disponíveis no cache de plugins e as configurações do 117 HD. O cliente consulta o Plugin Hub para obter os JARs faltantes que estiverem disponíveis.

## Compilação

```powershell
.\gradlew.bat --no-daemon --max-workers=1 jar bridgeJar
```

São gerados dois componentes em `build/libs`:

- `hd-extended-0.2.0.jar`, contendo apenas o complemento e seus shaders.
- `117hd-bridge-0.2.0.jar`, contendo o renderizador 117 HD e a integração de apresentação.

O inicializador de desenvolvimento carrega ambos na mesma sessão. Estes JARs locais ainda dependem da integração proposta para funcionar com o Plugin Hub.

## Créditos e licença

O renderizador é baseado no [117 HD](https://github.com/117HD/RLHD), originalmente criado por [117](https://twitter.com/117scape), commit `e4c44cfc58ab405b45e66e1122cc669883e0cc7e`. Mantém a licença BSD 2-Clause e os avisos de copyright. Os ativos de terceiros possuem seus próprios termos, documentados em `src/main/resources/rs117/hd/scene/textures/000_licenses.txt`.

O desenvolvimento da integração temporal e de backends Vulkan será feito sobre os dados da cena do 117 HD, com o mesmo princípio de um complemento independente.
