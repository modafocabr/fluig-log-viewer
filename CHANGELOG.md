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

### Corrigido
- Mensagem de regex inválida com pontuação dobrada ("inválida.:").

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
