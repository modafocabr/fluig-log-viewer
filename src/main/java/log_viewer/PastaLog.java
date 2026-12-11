package log_viewer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pasta de log do servidor e os arquivos que podem ser lidos.
 *
 * O nome do arquivo vem do navegador, entao nunca vira caminho direto: ele precisa
 * casar com o padrao permitido E existir como arquivo comum (nao link) dentro da pasta.
 */
public final class PastaLog {

    /** Nome simples: letras, numeros, ponto, hifen e sublinhado; termina em .log ou .csv, com data opcional. */
    private static final Pattern NOME_PERMITIDO =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,200}\\.(log|csv)(\\.\\d{4}-\\d{2}-\\d{2})?$");

    private static final Pattern DATA_NO_NOME = Pattern.compile("\\.(\\d{4}-\\d{2}-\\d{2})$");

    private final Path pasta;

    public PastaLog(Path pasta) {
        this.pasta = pasta.toAbsolutePath().normalize();
    }

    /** Pasta do WildFly: jboss.server.log.dir, ou jboss.server.base.dir/log. */
    public static PastaLog do_servidor() {
        String caminho = System.getProperty("jboss.server.log.dir");
        if (caminho == null || caminho.isEmpty()) {
            String base = System.getProperty("jboss.server.base.dir");
            if (base == null || base.isEmpty()) {
                throw new IllegalStateException("pasta de log nao encontrada nas propriedades do servidor");
            }
            caminho = base + File.separator + "log";
        }
        return new PastaLog(Paths.get(caminho));
    }

    public Path caminho() {
        return pasta;
    }

    /** Um arquivo da pasta, como a tela mostra. */
    public static final class ArquivoLog {
        public final String nome;
        public final String tipo;
        public final String data;
        /**
         * Dia do conteudo, AAAA-MM-DD: a data do nome ou, no server.log atual, o dia da
         * ultima escrita no fuso do servidor (o mesmo das linhas do log).
         */
        public final String dia;
        public final long bytes;
        public final String modificado_em;
        public final boolean atual;

        ArquivoLog(String nome, String tipo, String data, String dia, long bytes, String modificado_em, boolean atual) {
            this.nome = nome;
            this.tipo = tipo;
            this.data = data;
            this.dia = dia;
            this.bytes = bytes;
            this.modificado_em = modificado_em;
            this.atual = atual;
        }
    }

    /** Lista os arquivos permitidos, do mais recente para o mais antigo. */
    public List<ArquivoLog> listar() {
        File[] arquivos = pasta.toFile().listFiles();
        List<ArquivoLog> lista = new ArrayList<>();
        if (arquivos == null) {
            return lista;
        }
        Arrays.sort(arquivos, Comparator.comparing(File::getName));
        for (File arquivo : arquivos) {
            String nome = arquivo.getName();
            if (!NOME_PERMITIDO.matcher(nome).matches()) {
                continue;
            }
            Path caminho = arquivo.toPath();
            if (!Files.isRegularFile(caminho, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            Matcher data = DATA_NO_NOME.matcher(nome);
            boolean tem_data = data.find();
            Instant modificado = Instant.ofEpochMilli(arquivo.lastModified());
            lista.add(new ArquivoLog(
                    nome,
                    tipo_do_arquivo(nome),
                    tem_data ? data.group(1) : null,
                    tem_data ? data.group(1) : modificado.atZone(ZoneId.systemDefault()).toLocalDate().toString(),
                    arquivo.length(),
                    modificado.toString(),
                    !tem_data && nome.endsWith(".log")));
        }
        lista.sort(Comparator.comparing((ArquivoLog item) -> item.modificado_em).reversed());
        return lista;
    }

    /**
     * Resolve o nome pedido pelo navegador. Devolve null se o nome nao for permitido,
     * se nao existir, se for link ou se, resolvido, cair fora da pasta.
     */
    public Path resolver(String nome) {
        if (nome == null || !NOME_PERMITIDO.matcher(nome).matches()) {
            return null;
        }
        Path caminho = pasta.resolve(nome).normalize();
        if (!caminho.getParent().equals(pasta)) {
            return null;
        }
        if (!Files.isRegularFile(caminho, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(caminho)) {
            return null;
        }
        try {
            Path real = caminho.toRealPath();
            Path pasta_real = pasta.toRealPath();
            if (!pasta_real.equals(real.getParent())) {
                return null;
            }
        } catch (IOException erro) {
            return null;
        }
        return caminho;
    }

    static String tipo_do_arquivo(String nome) {
        if (nome.startsWith("server.log")) {
            return "server";
        }
        if (nome.endsWith(".csv")) {
            return "desempenho";
        }
        return "outro";
    }
}
