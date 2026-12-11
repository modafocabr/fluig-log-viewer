# Log Viewer para Fluig

[![build](https://github.com/modafocabr/fluig-log-viewer/actions/workflows/build.yml/badge.svg)](https://github.com/modafocabr/fluig-log-viewer/actions/workflows/build.yml)

Widget do TOTVS Fluig para ler os logs do servidor pelo navegador, restrita a administradores.

O Painel de Controle do Fluig baixa só o `server.log` do dia. Este projeto é um visualizador completo, no estilo do glogg, que vai numa página do Fluig como qualquer outra widget.

![Log Viewer: log em cima, resultados da busca embaixo](docs/tela-clara.png)

<details>
<summary>Modo escuro</summary>

![Log Viewer no modo escuro](docs/tela-escura.png)

</details>

![Resumo: linha do tempo e mensagens agrupadas](docs/tela-resumo.png)

![Rastreio: ocorrências por dia nos server.log do período](docs/tela-dias.png)

Os prints usam um log fictício.

## Recursos

- **Todos os arquivos da pasta de log**: o `server.log` atual, os dias anteriores (`server.log.AAAA-MM-DD`), os outros logs e os CSV de desempenho, agrupados no seletor.
- **Leitura de arquivo grande sem travar**: o servidor indexa as linhas e entrega por páginas; a tela desenha só as linhas visíveis (rolagem virtual). Um `server.log` de 180 MB abre normalmente.
- **Cores por nível** (ERROR, WARN, DEBUG/TRACE). Linhas de continuação (stack trace, SQL) herdam o nível da entrada.
- **Resumo de erros**: ERROR e WARN do arquivo numa linha do tempo (a cada 10 minutos) e agrupados pela mensagem, com números e ids ignorados. Mostra quantas vezes cada um aconteceu e a primeira e a última vez. Clique na barra leva ao horário; clique na mensagem busca todas as ocorrências.
- **Rastrear em vários dias** (botão **Dias**, ou **Rastrear dias** na busca): conta a busca atual nos `server.log` dos últimos 7, 30 ou 90 dias (ou de todos) e mostra as ocorrências por dia, a primeira e a última vez e em quantos dias aconteceu. Serve para saber desde quando um erro aparece. Clique num dia abre aquele arquivo já com a busca; cada mensagem do resumo também tem o botão para rastrear. Sem termo, conta as entradas do nível marcado.
- **Busca no servidor**: texto ou regex, diferenciando maiúsculas ou não, filtro por nível e por horário (de/até). Resultados numa segunda área, como no glogg, com o trecho achado marcado. Clique leva à linha.
- **Marcadores**: clique no número da linha ou tecla `M`. Ficam salvos por arquivo no navegador.
- **Destaques**: regras de texto ou regex que pintam a linha inteira em uma de seis cores. Valem para todos os arquivos.
- **Acompanhar** (`F`): segue o fim do arquivo enquanto ele cresce.
- **Ir para a linha** e **baixar** o arquivo compactado em zip.
- Divisor arrastável entre o log e os resultados; modo escuro do Fluig.

### Atalhos

| Tecla | Ação |
| --- | --- |
| setas, PgUp/PgDn, Home/End | navegar |
| `M` | marcar ou desmarcar a linha selecionada |
| `]` e `[` | próximo e anterior marcador |
| `N` e `Shift+N` | próximo e anterior resultado da busca |
| `F` | acompanhar o fim do arquivo |
| `G` | ir para a linha |
| `/` | ir para a busca |

## Segurança

O log do servidor tem informação sensível (URLs internas, consultas, dados de usuário, stack traces). Por isso:

1. **Toda verificação é feita no servidor, a cada chamada.** O backend não confia em nada que o navegador informe. Ele repassa o cookie de sessão do usuário, só para o endereço local (`127.0.0.1`), às APIs públicas do próprio Fluig:
   - `GET /api/public/2.0/users/getCurrent` diz quem está logado;
   - `POST /api/public/ecm/dataset/datasets` lê o `adminUser` desse usuário no dataset `colleague`.

   O resultado fica em cache pela assinatura SHA-256 do cookie (o cookie em si não é guardado): 30 segundos quando o `colleague` respondeu, 5 segundos para sessão inválida e nada quando a consulta ao `colleague` falhou (a próxima chamada tenta de novo).
2. **Só usuário com o papel `admin` vê o log.** Sem sessão válida, a resposta é HTTP 401. Usuário que não é administrador recebe HTTP 403. Em nenhum dos dois casos vai dado de log ou do servidor na resposta.
3. **Nome de arquivo conferido**: só nomes de log (`.log`, `.csv`, com data opcional), resolvidos dentro da pasta de log do servidor, sem link simbólico e sem `..`.
4. **Contra link forjado**: toda rota exige o cabeçalho `X-Log-Viewer: 1`, que só o `fetch` da própria tela manda. Uma imagem ou link em outra página, que o navegador abriria com o cookie do admin, recebe 403. O download, que abre por link, usa um token de uso único pedido antes pela tela (`preparar_download`), preso ao arquivo e ao usuário, válido por 60 segundos.
5. **Busca protegida**: regex com prazo (uma expressão catastrófica não prende o servidor), no máximo 1000 resultados por chamada e 8 segundos por varredura. A busca e o rastreio conferem o prazo a cada linha: uma linha cuja regex passe de 1 segundo é ignorada e o total de ignoradas aparece na tela. Varreduras de arquivo grande (acima de 16 MB) ficam limitadas a duas ao mesmo tempo.
6. **Auditoria**: grava no `server.log`, com a categoria `log_viewer`, o login, o código do usuário e o IP (e o `X-Forwarded-For`, se vier) de quem leu cada arquivo, resumiu, buscou (com o termo), rastreou e baixou. Leituras e rastreios repetidos entram uma vez a cada 30 minutos. O termo vai sem quebras de linha e cortado em 200 caracteres, para não forjar linhas no log.
7. O `Host` da requisição não é usado para montar URL e o cookie não é gravado em log nem devolvido.
8. Respostas com `Cache-Control: no-store` e `X-Content-Type-Options: nosniff`.
9. Na tela, todo conteúdo vindo do servidor é escrito com `textContent` (sem `innerHTML`). Regex de destaque lenta é desligada sozinha, e se uma abertura travar, a seguinte volta sem as regras com regex.

### Servidor com várias empresas

O Fluig grava um único `server.log` para todas as empresas do servidor, e as linhas não indicam a empresa. Por isso:

- o admin de qualquer empresa vê o log do servidor inteiro, com o que aconteceu nas outras empresas;
- não existe filtro por empresa.

Em servidor compartilhado entre clientes diferentes, avalie isso antes de instalar.

## Requisitos

- Fluig 1.7 ou superior (Java 11). Testado no Fluig 2.0 (Voyager) em nuvem TOTVS.
- Para compilar: JDK 11 ou superior e Maven 3.8 ou superior.

## Baixar

O `.war` pronto fica em [Releases](https://github.com/modafocabr/fluig-log-viewer/releases). Cada versão é compilada e testada pelo GitHub Actions.

## Compilar

```bash
mvn clean package
```

Roda os testes e gera `target/wcm_log_viewer.war`.

Com a pasta do projeto num serviço de sincronização (OneDrive, Dropbox), o `clean` pode falhar porque a pasta `target` fica presa. O `mvn package` sozinho também serve: o pom apaga a pasta montada do `.war` e recopia os recursos a cada build, para nenhum arquivo velho entrar no pacote.

O `.war` não sai do export do Fluig Studio porque o projeto tem código Java. O Maven monta o pacote no mesmo formato do Studio (`WEB-INF/classes` com `application.info`, `.ftl` e `.properties`; `resources/` na raiz) e acrescenta as classes Java e o `gson`.

## Instalar

1. Painel de Controle > Central de Componentes > enviar o `wcm_log_viewer.war` (baixado de Releases ou compilado).
2. Esperar o deploy (um ou dois minutos).
3. Criar uma página (de preferência visível só para administradores) e adicionar a widget **Log Viewer**, categoria **Administração**.
4. Publicar a página e abrir logado como administrador.

Ao atualizar para uma versão nova, recarregar a página com Ctrl+F5: o navegador pode manter o `.js` e o `.css` antigos em cache.

## API

Tudo sob `/wcm_log_viewer/api/`, só `GET`, sempre com a checagem de sessão e admin. Toda rota menos `download` exige o cabeçalho `X-Log-Viewer: 1`.

| Rota | Parâmetros | Devolve |
| --- | --- | --- |
| `sessao` | | login do usuário |
| `arquivos` | | arquivos da pasta de log (nome, tipo, data, dia do conteúdo, tamanho) |
| `info` | `arquivo` | total de linhas, tamanho e `geracao` (muda quando o arquivo é trocado na rotação) |
| `linhas` | `arquivo`, `inicio`, `quantidade` (até 2000) | linhas com nível |
| `busca` | `arquivo`, `termo`, `regex`, `maiusculas`, `niveis`, `de`, `ate`, `inicio`, `limite`, `estado_nivel`, `estado_minuto` | resultados, onde continuar e o nível e o minuto da entrada em que parou (repassar na continuação). Sem termo, só as entradas (cabeçalhos) |
| `resumo` | `arquivo` | ERROR/WARN por intervalo e mensagens agrupadas (`completo: false` enquanto ainda analisa; chamar de novo) |
| `contagem` | `arquivo`, `termo`, `regex`, `maiusculas`, `niveis`, `de`, `ate` | total, primeira e última ocorrência (`completo: false` enquanto ainda conta; chamar de novo) |
| `preparar_download` | `arquivo`, `zip` | token de uso único, válido por 60 s |
| `download` | `token` | o arquivo (o tamanho do momento da abertura) |

## Estrutura

```text
log-viewer/
├── pom.xml
├── apoio/
│   └── escapar_properties.js       converte os .properties para \uXXXX
└── src/
    ├── main/
    │   ├── java/log_viewer/
    │   │   ├── ApiServlet.java          rotas da API
    │   │   ├── AutenticacaoFluig.java   sessão e admin conferidos no Fluig
    │   │   ├── PastaLog.java            lista e resolve os arquivos de log
    │   │   ├── IndiceLinhas.java        índice das linhas (incremental)
    │   │   ├── FormatoLog.java          cabeçalho, nível e horário da linha
    │   │   ├── BuscaLog.java            busca com prazo
    │   │   ├── ResumoLog.java           linha do tempo e erros agrupados (incremental)
    │   │   └── ContagemLog.java         contagem de uma busca por arquivo, para o rastreio (incremental)
    │   ├── resources/
    │   │   ├── application.info
    │   │   ├── view.ftl / edit.ftl
    │   │   └── wcm_log_viewer*.properties   pt_BR, en_US, es
    │   └── webapp/
    │       ├── WEB-INF/{web.xml, jboss-web.xml}
    │       └── resources/{js, css, images}
    └── test/java/log_viewer/       testes JUnit
```

## Textos (i18n)

Os textos ficam em `src/main/resources/wcm_log_viewer_<idioma>.properties`. Depois de editar, rodar:

```bash
node apoio/escapar_properties.js
```

O script converte os acentos para `\uXXXX` (o Fluig lê `.properties` como ISO-8859-1) e regera o arquivo base a partir do `pt_BR`.

## Limitações

- Em cluster, a widget lê só o log do nó que atendeu a requisição.
- Marcadores e destaques ficam no navegador de quem usa (não são compartilhados).
- O rastreio lê só os `server.log` que ainda estão na pasta. A primeira passada lê cada arquivo inteiro (cerca de 100 MB por segundo); repetir a mesma busca usa o cache do servidor e, no arquivo do dia, lê só o trecho novo.

## Licença

[MIT](LICENSE).

## Autor

Matheus Rocha
