/*
 * Log Viewer - sonda (v0.1.1)
 *
 * Chama o backend da propria widget (/log_viewer/api/sonda) e mostra o resultado.
 * O backend confere a sessao e o admin no servidor; esta tela so exibe.
 *
 * Este arquivo nao leva cifrao seguido de chave, nem colchete seguido de igual,
 * porque o .js da widget pode passar pelo FreeMarker e quebrar.
 * Os textos traduzidos vem do bloco JSON no view.ftl.
 */
var LogViewer = SuperWidget.extend({

    ENDERECO_SONDA: '/log_viewer/api/sonda',

    textos: {},
    relatorio: null,

    init: function () {
        this.raiz = document.getElementById('logViewer_' + this.instanceId);
        this.textos = this.ler_textos();
    },

    bindings: {
        local: {
            'executar': ['click_executar'],
            'copiar': ['click_copiar']
        }
    },

    ler_textos: function () {
        const bloco = document.getElementById('logViewerTextos_' + this.instanceId);
        if (!bloco) {
            return {};
        }
        try {
            return JSON.parse(bloco.textContent);
        } catch (erro) {
            return {};
        }
    },

    elemento: function (marcador) {
        return this.raiz.querySelector('[data-' + marcador + ']');
    },

    executar: async function () {
        const botao_executar = this.elemento('executar');
        botao_executar.disabled = true;
        this.mostrar_resumo('alert-info', this.textos.executando);
        this.esconder_secoes();

        try {
            const resposta = await fetch(this.ENDERECO_SONDA, {
                method: 'GET',
                credentials: 'same-origin',
                headers: { 'Accept': 'application/json' }
            });
            const corpo = await resposta.text();
            let relatorio = null;
            try {
                relatorio = JSON.parse(corpo);
            } catch (erro) {
                relatorio = null;
            }

            if (!relatorio) {
                this.mostrar_resumo('alert-danger', this.textos.erro_backend + ' HTTP ' + resposta.status);
                return;
            }

            this.relatorio = relatorio;
            this.elemento('copiar').disabled = false;
            this.mostrar_json(relatorio);

            if (resposta.status === 401) {
                this.mostrar_resumo('alert-danger', this.textos.nao_autenticado);
            } else if (resposta.status === 403) {
                this.mostrar_resumo('alert-warning', this.textos.sem_permissao);
            } else if (resposta.ok) {
                this.mostrar_resumo('alert-success', this.textos.ok);
                this.mostrar_arquivos(relatorio.log || {});
                this.mostrar_linhas(relatorio.log || {});
            } else {
                this.mostrar_resumo('alert-danger', this.textos.erro_backend + ' HTTP ' + resposta.status);
            }
        } catch (erro) {
            this.mostrar_resumo('alert-danger', this.textos.erro_backend + ' ' + String(erro && erro.message || erro));
        } finally {
            botao_executar.disabled = false;
        }
    },

    copiar: async function () {
        if (!this.relatorio) {
            return;
        }
        const texto = JSON.stringify(this.relatorio, null, 2);
        try {
            await navigator.clipboard.writeText(texto);
            FLUIGC.toast({ title: '', message: this.textos.copiado, type: 'success' });
        } catch (erro) {
            // Sem permissao de area de transferencia: o JSON continua na tela para copiar na mao
            const bloco_json = this.elemento('json');
            const selecao = window.getSelection();
            const intervalo = document.createRange();
            intervalo.selectNodeContents(bloco_json);
            selecao.removeAllRanges();
            selecao.addRange(intervalo);
        }
    },

    mostrar_resumo: function (classe, texto) {
        const resumo = this.elemento('resumo');
        resumo.className = 'alert ' + classe;
        resumo.textContent = texto || '';
        resumo.hidden = false;
    },

    esconder_secoes: function () {
        ['secao-arquivos', 'secao-linhas', 'secao-json'].forEach((marcador) => {
            this.elemento(marcador).hidden = true;
        });
    },

    mostrar_json: function (relatorio) {
        this.elemento('json').textContent = JSON.stringify(relatorio, null, 2);
        this.elemento('secao-json').hidden = false;
    },

    mostrar_arquivos: function (log) {
        const corpo_tabela = this.elemento('arquivos');
        const fragmento = document.createDocumentFragment();
        const arquivos = Array.isArray(log.arquivos) ? log.arquivos : [];

        if (arquivos.length === 0) {
            const linha = document.createElement('tr');
            const celula = document.createElement('td');
            celula.colSpan = 3;
            celula.textContent = this.textos.sem_arquivos;
            linha.appendChild(celula);
            fragmento.appendChild(linha);
        }

        arquivos.forEach((arquivo) => {
            const linha = document.createElement('tr');
            [arquivo.nome, this.formatar_tamanho(arquivo.bytes), this.formatar_data(arquivo.modificado_em)].forEach((valor) => {
                const celula = document.createElement('td');
                celula.textContent = valor;
                linha.appendChild(celula);
            });
            fragmento.appendChild(linha);
        });

        corpo_tabela.replaceChildren(fragmento);
        this.elemento('secao-arquivos').hidden = false;
    },

    mostrar_linhas: function (log) {
        const linhas = Array.isArray(log.ultimas_linhas_server_log) ? log.ultimas_linhas_server_log : [];
        this.elemento('linhas').textContent = linhas.join('\n');
        this.elemento('secao-linhas').hidden = false;
    },

    formatar_tamanho: function (bytes) {
        const valor = Number(bytes) || 0;
        const unidades = ['B', 'KB', 'MB', 'GB'];
        let indice = 0;
        let tamanho = valor;
        while (tamanho >= 1024 && indice < unidades.length - 1) {
            tamanho = tamanho / 1024;
            indice++;
        }
        return tamanho.toLocaleString(undefined, { maximumFractionDigits: 1 }) + ' ' + unidades[indice];
    },

    formatar_data: function (texto_iso) {
        const data = new Date(texto_iso);
        return isNaN(data.getTime()) ? String(texto_iso) : data.toLocaleString();
    }
});
