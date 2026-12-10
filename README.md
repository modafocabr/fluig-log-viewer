# Log Viewer para Fluig

Widget do TOTVS Fluig para ler os logs do servidor pelo navegador, restrita a administradores.

O Painel de Controle do Fluig baixa só o `server.log` do dia. A ideia deste projeto é um visualizador completo, no estilo do glogg:
- todos os arquivos de log que o servidor guarda;
- busca com regex e filtro por nível e horário;
- marcadores, regras de destaque e acompanhamento ao vivo.

## Estado atual: v0.1.0 (sonda)

Esta versão ainda não é o visualizador. É uma **sonda** que confere, no servidor de destino, o que o visualizador vai precisar:

- se o Fluig carrega o backend Java da widget;
- se a sessão do usuário é reconhecida no servidor e se ele é administrador;
- onde fica a pasta de log, quais arquivos existem (com tamanho e data) e se dá para ler;
- o formato das linhas do `server.log` (as últimas 50).

O relatório da sonda pode ser copiado em JSON pela própria tela.

## Segurança

O log do servidor tem informação sensível (URLs internas, consultas, dados de usuário, stack traces). Por isso:

1. **Toda verificação é feita no servidor.** O backend não confia em nada que o navegador informe. A cada requisição ele repassa o cookie de sessão do usuário, só para o endereço local (`127.0.0.1`), às APIs públicas do próprio Fluig:
   - `GET /api/public/2.0/users/getCurrent` diz quem está logado;
   - `POST /api/public/ecm/dataset/datasets` lê o `adminUser` desse usuário no dataset `colleague`.
2. **Só usuário com o papel `admin` vê o log.** Sem sessão válida, a resposta é HTTP 401. Usuário que não é administrador recebe HTTP 403. Em nenhum dos dois casos vai dado de log na resposta.
3. O `Host` da requisição não é usado para montar URL: o cookie nunca é enviado para fora do servidor.
4. O cookie não é gravado em log nem devolvido na resposta.
5. Respostas com `Cache-Control: no-store` e `X-Content-Type-Options: nosniff`.
6. Na tela, todo conteúdo vindo do servidor é escrito com `textContent` (sem `innerHTML`).

### Servidor com várias empresas

O Fluig grava um único `server.log` para todas as empresas do servidor, e as linhas não indicam a empresa. Por isso:

- o admin de qualquer empresa vê o log do servidor inteiro, com o que aconteceu nas outras empresas;
- não existe filtro por empresa.

Em servidor compartilhado entre clientes diferentes, avalie isso antes de instalar.

## Requisitos

- Fluig 1.7 ou superior (Java 11). Alvo principal: Fluig 2.0 (Voyager).
- Para compilar: JDK 11 ou superior e Maven 3.8 ou superior.

## Compilar

```bash
mvn clean package
```

Gera `target/log_viewer.war`.

O `.war` não sai do export do Fluig Studio porque o projeto tem código Java. O Maven monta o pacote no mesmo formato do Studio (`WEB-INF/classes` com `application.info`, `.ftl` e `.properties`; `resources/` na raiz) e acrescenta as classes Java e o `gson`.

## Instalar

1. Painel de Controle > Central de Componentes > enviar `target/log_viewer.war`.
2. Esperar o deploy (um ou dois minutos).
3. Criar uma página (de preferência com acesso só para administradores) e adicionar a widget **Log Viewer**, categoria Administração.
4. Abrir a página logado como administrador e clicar em **Executar sonda**.

## Estrutura

```text
log-viewer/
├── pom.xml
├── apoio/
│   └── escapar_properties.js      converte os .properties para \uXXXX
└── src/main/
    ├── java/log_viewer/
    │   ├── AutenticacaoFluig.java  sessão e admin conferidos no Fluig
    │   └── SondaServlet.java       GET /log_viewer/api/sonda
    ├── resources/
    │   ├── application.info
    │   ├── view.ftl / edit.ftl
    │   └── log_viewer*.properties  pt_BR, en_US, es
    └── webapp/
        ├── WEB-INF/{web.xml, jboss-web.xml}
        └── resources/{js, css, images}
```

## Textos (i18n)

Os textos ficam em `src/main/resources/log_viewer_<idioma>.properties`. Depois de editar, rodar:

```bash
node apoio/escapar_properties.js
```

O script converte os acentos para `\uXXXX` (o Fluig lê `.properties` como ISO-8859-1) e regera o arquivo base a partir do `pt_BR`.

## Próximos passos

Depois da sonda validada no servidor:

- [ ] API de arquivos: listar e ler por blocos (sem carregar o arquivo inteiro), com nome validado por lista do servidor.
- [ ] Busca e filtro no servidor (texto, regex, nível, horário), com paginação.
- [ ] Tela em duas áreas (log e resultados da busca), rolagem virtual, marcadores, regras de destaque, follow.
- [ ] Download do arquivo escolhido.
- [ ] Registro de auditoria de quem abriu qual log.

## Autor

Matheus Rocha
