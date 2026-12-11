# Changelog

## [0.4.0] - 2026-12-11

### Adicionado
- Rastrear em vários dias (botão **Dias** e **Rastrear dias** na busca): conta a busca atual nos `server.log` do período (7, 30, 90 dias ou todos), com gráfico de ocorrências por dia, tabela com total, primeira e última hora de cada dia e o resumo do período (total, em quantos dias, primeira e última vez).
- Clique num dia abre o arquivo daquele dia na primeira ocorrência e roda a busca; clique na hora vai à primeira ou à última.
- Botão de rastrear em cada mensagem agrupada do resumo.
- Rota `contagem` na API. A contagem lê o arquivo direto (sem índice de linhas), é incremental e fica em cache por arquivo e critério. Sem termo, conta só as entradas do nível.
- Campo `dia` na lista de arquivos (no `server.log` atual, o dia da última escrita no fuso do servidor).

### Alterado
- O filtro de nível, horário e padrão de uma linha ficou num só método, usado pela busca e pela contagem.
- Busca sem termo traz só as entradas (cabeçalhos) do nível ou horário, igual à contagem; busca sem termo, nível e horário mostra um aviso em vez de listar o arquivo inteiro.
- A caixa DEBUG também traz TRACE.
- Mensagens de erro pelo código: arquivo indisponível, pedido recusado e erro interno do servidor, cada uma com texto próprio. O aviso vermelho some na próxima chamada que dá certo.
- Marcadores do `server.log` atual ficam presos ao dia (o arquivo troca de nome a meia-noite).
- Atalhos funcionam com Caps Lock; N e Shift+N decididos pelo Shift.
- Textos: "Ocorrências" no lugar de "Vezes", plurais com uma ocorrência, campos de horário sem "(HH:mm)", nomes das cores no leitor de tela, ajustes no inglês.

### Corrigido
- Rotação para um arquivo maior que o anterior: o índice de linhas, o resumo e a contagem só percebiam a troca quando o arquivo novo era menor. Agora conferem também a identidade do arquivo (`fileKey` e começo do conteúdo).
- A contagem conferia o prazo a cada 1024 linhas: uma regex lenta passava muito do prazo. Agora confere a cada linha, como a busca.
- A busca pulava sem aviso a linha em que o prazo da chamada acabava. Agora a linha é refeita na chamada seguinte, e só a linha que passa de 1 segundo sozinha é ignorada (e contada).
- Pilha com mais de 500 linhas perdia o nível na continuação da busca: o nível e o minuto passam de uma chamada para a outra.
- O cache da checagem de admin guardava o resultado mesmo quando a consulta ao `colleague` falhava.
- Total de linhas e posição lidos juntos (outra requisição podia refazer o índice no meio).
- Download do arquivo que cresce: o `Content-Length` e a cópia usam o mesmo tamanho. Arquivo que sumiu dá erro em vez de zip vazio.
- Rolagem até o fim em arquivo grande (acima de ~333 mil linhas, onde a barra fica proporcional): o bloco de linhas passava do fim da área, a rolagem esticava e encolhia e a tela ficava tremendo; a última linha do arquivo também não aparecia. A largura da lista agora só cresce, para a barra horizontal não aparecer e sumir ao passar por linhas longas.
- Linhas com "…" no fim do arquivo do dia: a última página vinha pela metade enquanto o arquivo crescia e não era pedida de novo.
- Acompanhar o `server.log` na virada do dia reabre o arquivo novo e continua acompanhando.
- O total de linhas cresce com qualquer resposta (páginas, busca, resumo) e ao abrir um dia numa linha além do total conhecido.
- Atualizar a lista de arquivos não reabre o arquivo aberto, a não ser que ele tenha sumido ou virado.
- Proteção contra travamento por regex de destaque disparava com duas abas abertas ao mesmo tempo.
- A marcação da busca no navegador agora tem limite de tamanho e de tempo, como os destaques.
- Divisor arrastável não soltava com o ponteiro fora da janela.
- Clique num resultado devolve o foco ao log (os atalhos voltam a funcionar).
- Visual: selo WARN legível no tema claro, barra de aviso com borda, dica do gráfico embaixo (não cobre a barra), eixo dos dias sem rótulos encavalados, linha do tempo em tela estreita, foco visível no divisor e nos links das tabelas.
- Mensagem de regex inválida com pontuação dobrada ("inválida.:").
- "Carregando" aparece antes de a tela abrir.
- Build: a pasta montada do `.war` é apagada a cada build (o `.js` e o `.css` antigos podiam entrar no pacote).

### Segurança
- Toda rota exige o cabeçalho `X-Log-Viewer: 1` (contra link ou imagem forjada em outra página). Download por token de uso único.
- Auditoria de leitura, resumo, busca, rastreio e download, com usuário e IP, sem quebra de linha no texto gravado.
- Workflow do GitHub com permissão só de leitura; só o job de release escreve.
- Textos nos atributos do `view.ftl` escapados com `?html`.

## [0.3.0] - 2026-12-10

### Adicionado
- Resumo do arquivo (botão **Resumo**): linha do tempo de ERROR e WARN a cada 10 minutos e tabela com as mensagens agrupadas (nível, categoria e mensagem sem números e ids), com total, primeira e última ocorrência.
- Clique numa barra vai ao horário; clique numa mensagem busca todas as ocorrências; clique na hora vai à primeira ou à última.
- Rota `resumo` na API. A análise é incremental e fica em cache: no `server.log` atual, cada pedido lê só o trecho novo. Arquivo grande é analisado em partes (prazo por pedido).

## [0.2.0] - 2026-12-10

### Adicionado
- Visualizador completo no lugar da sonda: seletor com todos os arquivos da pasta de log, rolagem virtual, cores por nível, busca no servidor (texto, regex, maiúsculas, níveis, horário) com área de resultados, marcadores por arquivo, destaques por cor, acompanhar o fim do arquivo, ir para a linha, download em zip e atalhos de teclado.
- API `/wcm_log_viewer/api/` com as rotas `sessao`, `arquivos`, `info`, `linhas`, `busca` e `download`, todas com checagem de sessão e papel admin.
- Índice de linhas em cache, atualizado só no trecho novo quando o arquivo cresce.
- Busca com prazo por regex e por chamada, e limite de resultados.
- Auditoria no `server.log` de quem abriu ou baixou cada arquivo.
- Cache de 60 s da checagem de sessão, pela assinatura do cookie.
- Testes JUnit da pasta, do índice e da busca.

### Alterado
- Código da widget de `log_viewer` para `wcm_log_viewer` (o código antigo ficou preso na fila de deploy do Fluig depois da primeira tentativa que falhou).
- A checagem local tenta `127.0.0.1:8080` primeiro.

### Removido
- Sonda (`/api/sonda`).

## [0.1.1] - 2026-12-10

### Corrigido
- HTTP 500 na sonda no Fluig (WildFly 18): o cliente HTTP passou de `java.net.http.HttpClient` para `HttpURLConnection` (módulo `java.base`), visível para qualquer deployment.

### Adicionado
- Erro inesperado na sonda vira JSON com o tipo da exceção e a cadeia de causas, e a pilha completa vai para o `server.log` com a marca `log_viewer: falha na sonda`.

## [0.1.0] - 2026-12-10

### Adicionado
- Sonda (`GET /log_viewer/api/sonda`): confere sessão e administrador no próprio Fluig, lista a pasta de log e mostra as últimas 50 linhas do `server.log` (só para administrador).
- Widget com a tela da sonda, textos em pt_BR, en_US e es, e cópia do relatório em JSON.
- Build Maven gerando `log_viewer.war`.

### Corrigido
- `developer.url` no `application.info`: sem ele o Fluig recusava o deploy (`developerUrl must not be null`).
