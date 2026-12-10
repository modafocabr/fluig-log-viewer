# Changelog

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
