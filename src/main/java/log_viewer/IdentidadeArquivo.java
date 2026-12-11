package log_viewer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Objects;

/**
 * Diz se o arquivo num caminho ainda e o mesmo da leitura anterior.
 *
 * O server.log gira a meia-noite: o arquivo e renomeado e nasce outro com o mesmo nome.
 * So "o arquivo encolheu" nao basta, porque o novo pode passar do tamanho que o antigo
 * tinha quando foi lido. Por isso a comparacao usa a identidade do sistema de arquivos
 * (fileKey: inode no Linux; nulo no Windows) e os primeiros bytes do arquivo, que no
 * server.log sao a data e hora da primeira linha.
 */
final class IdentidadeArquivo {

    private static final int TAMANHO_CABECA = 64;

    private boolean conhecida;
    private Object chave;
    private byte[] cabeca = new byte[0];

    /**
     * Confere e guarda a identidade atual. Devolve false se o arquivo foi trocado
     * (na primeira chamada, true).
     */
    boolean conferir(Path arquivo) throws IOException {
        BasicFileAttributes atributos = Files.readAttributes(arquivo, BasicFileAttributes.class);
        Object chave_atual = atributos.fileKey();
        byte[] cabeca_atual = ler_cabeca(arquivo, (int) Math.min(TAMANHO_CABECA, atributos.size()));
        boolean mesmo = !conhecida || (Objects.equals(chave, chave_atual) && comeca_com(cabeca_atual, cabeca));
        conhecida = true;
        chave = chave_atual;
        cabeca = cabeca_atual;
        return mesmo;
    }

    void esquecer() {
        conhecida = false;
        chave = null;
        cabeca = new byte[0];
    }

    private static boolean comeca_com(byte[] atual, byte[] anterior) {
        return atual.length >= anterior.length && Arrays.equals(Arrays.copyOf(atual, anterior.length), anterior);
    }

    private static byte[] ler_cabeca(Path arquivo, int tamanho) throws IOException {
        if (tamanho <= 0) {
            return new byte[0];
        }
        ByteBuffer bloco = ByteBuffer.allocate(tamanho);
        try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
            while (bloco.hasRemaining() && canal.read(bloco, bloco.position()) > 0) {
                // le ate encher ou acabar
            }
        }
        return Arrays.copyOf(bloco.array(), bloco.position());
    }
}
