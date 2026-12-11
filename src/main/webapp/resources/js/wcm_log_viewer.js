/*
 * Log Viewer para Fluig (v0.4.0)
 *
 * Tela de leitura dos logs do servidor, no estilo do glogg: o log em cima, os
 * resultados da busca embaixo, marcadores, destaques por cor e acompanhamento ao vivo.
 *
 * Toda leitura passa pela API da propria widget (/wcm_log_viewer/api), que confere
 * a sessao e o papel admin no servidor a cada chamada. Esta tela so exibe.
 * Texto vindo do servidor entra no DOM so por textContent.
 *
 * Este arquivo nao leva cifrao seguido de chave, nem colchete seguido de igual,
 * porque o .js da widget pode passar pelo FreeMarker e quebrar.
 */
var LogViewer = SuperWidget.extend({

    API: '/wcm_log_viewer/api/',
    ALTURA_LINHA: 18,
    LINHAS_POR_PAGINA: 500,
    MAXIMO_PAGINAS_EM_CACHE: 40,
    MAXIMO_RESULTADOS: 10000,
    RESULTADOS_POR_PEDIDO: 500,
    INTERVALO_ACOMPANHAR_MS: 3000,
    ALTURA_MAXIMA_ROLAGEM: 6000000,
    CHAVE_ARMAZENAMENTO: 'wcm_log_viewer.',
    // Destaque com regex roda em cada linha desenhada: texto testado limitado e regra lenta desligada
    TAMANHO_MAXIMO_DESTAQUE: 2000,
    TEMPO_MAXIMO_DESTAQUE_MS: 50,
    PRAZO_TRAVAMENTO_MS: 15000,

    bindings: {
        local: {},
        global: {}
    },

    init: function () {
        this.raiz = document.getElementById('wcmLogViewer_' + this.instanceId);
        if (!this.raiz) {
            return;
        }
        this.textos = this.ler_textos();
        this.estado = {
            arquivos: [],
            arquivo: null,
            total_linhas: 0,
            paginas: new Map(),
            pedidos: new Set(),
            selecionada: -1,
            marcadores: new Set(),
            destaques: this.ler_armazenado('destaques', []).filter((regra) => regra && typeof regra.texto === 'string'
                && regra.texto && /^[1-6]$/.test(String(regra.cor))),
            busca: null,
            resultados: [],
            sequencia_busca: 0,
            acompanhando: false,
            temporizador: null,
            rolagem_programada: false,
            resumo: null,
            sequencia_resumo: 0,
            rastreio: null,
            sequencia_rastreio: 0
        };
        this.destaques_desligados = this.recuperar_de_travamento();
        this.destaques_compilados = this.compilar_destaques();

        this.montar_listas();
        this.ligar_eventos();
        this.aplicar_altura_salva();
        this.iniciar();
        if (this.destaques_desligados) {
            this.avisar(this.textos.destaques_desligados);
        }
    },

    // Uma regex de destaque catastrofica trava a aba a cada abertura, antes de dar tempo de
    // remover. A marca fica gravada ate a tela terminar de desenhar; se ela ainda estiver la
    // na abertura seguinte, a anterior nao terminou e as regras com regex voltam desligadas.
    // A marca leva o momento e a aba: outra aba abrindo ao mesmo tempo deixa uma marca recente,
    // que nao conta. So vale como travamento a marca com mais de PRAZO_TRAVAMENTO_MS.
    recuperar_de_travamento: function () {
        const marca = this.ler_armazenado('abrindo', null);
        const travou = !!(marca && typeof marca === 'object' && typeof marca.momento === 'number'
            && Date.now() - marca.momento > this.PRAZO_TRAVAMENTO_MS);
        let desligou = false;
        if (travou) {
            const antes = this.estado.destaques.length;
            this.estado.destaques = this.estado.destaques.filter((regra) => !regra.regex);
            this.gravar_armazenado('destaques', this.estado.destaques);
            desligou = this.estado.destaques.length !== antes;
        }
        this.aba = Math.random().toString(36).slice(2);
        this.gravar_armazenado('abrindo', { momento: Date.now(), aba: this.aba });
        // Com a aba travada nada disso roda; a marca fica para a proxima abertura
        window.setTimeout(() => this.apagar_marca_abertura(), 5000);
        window.addEventListener('pagehide', () => this.apagar_marca_abertura());
        return desligou;
    },

    apagar_marca_abertura: function () {
        const marca = this.ler_armazenado('abrindo', null);
        if (marca && marca.aba === this.aba) {
            try {
                window.localStorage.removeItem(this.CHAVE_ARMAZENAMENTO + 'abrindo');
            } catch (erro) {
                // sem armazenamento local
            }
        }
    },

    avisar: function (mensagem) {
        FLUIGC.toast({ title: '', message: mensagem, type: 'warning' });
    },

    // ------------------------------------------------------------------
    // Inicio e API
    // ------------------------------------------------------------------

    iniciar: async function () {
        this.mostrar_info(this.textos.carregando);
        try {
            await this.chamar('sessao');
            this.elemento('carregando').hidden = true;
            this.elemento('conteudo').hidden = false;
            this.lista_principal.atualizar();
            this.lista_resultados.atualizar();
            await this.carregar_arquivos();
        } catch (erro) {
            this.tratar_erro(erro);
        }
    },

    chamar: async function (rota, parametros) {
        const consulta = new URLSearchParams();
        Object.keys(parametros || {}).forEach((chave) => {
            const valor = parametros[chave];
            if (valor !== undefined && valor !== null && valor !== '') {
                consulta.append(chave, String(valor));
            }
        });
        const endereco = this.API + rota + (consulta.toString() ? '?' + consulta.toString() : '');
        let resposta;
        try {
            // O cabecalho X-Log-Viewer prova ao servidor que o pedido saiu desta tela (contra link forjado)
            resposta = await fetch(endereco, {
                method: 'GET',
                credentials: 'same-origin',
                headers: { 'Accept': 'application/json', 'X-Log-Viewer': '1' }
            });
        } catch (erro) {
            throw { status: 0, codigo: 'rede' };
        }
        let corpo = null;
        try {
            corpo = await resposta.json();
        } catch (erro) {
            corpo = null;
        }
        if (!resposta.ok) {
            throw {
                status: resposta.status,
                codigo: corpo && corpo.erro,
                detalhe: corpo && corpo.detalhe
            };
        }
        this.elemento('aviso').hidden = true;
        return corpo;
    },

    tratar_erro: function (erro) {
        const status = erro && erro.status;
        const codigo = erro && erro.codigo;
        let mensagem = this.textos.erro_servidor;
        if (status === 401) {
            mensagem = this.textos.nao_autenticado;
        } else if (status === 403) {
            mensagem = this.textos.sem_permissao;
        } else if (codigo === 'arquivo_invalido') {
            mensagem = this.textos.arquivo_indisponivel;
        } else if (codigo === 'parametro_invalido' || codigo === 'termo_longo' || codigo === 'criterio_vazio') {
            mensagem = this.textos.pedido_invalido;
        } else if (codigo === 'interno') {
            mensagem = this.textos.erro_interno + (erro.detalhe ? ': ' + erro.detalhe : '');
        }
        this.elemento('carregando').hidden = true;
        if (status === 401 || status === 403) {
            this.elemento('conteudo').hidden = true;
            this.parar_acompanhamento();
        }
        const aviso = this.elemento('aviso');
        aviso.textContent = mensagem;
        aviso.hidden = false;
    },

    // ------------------------------------------------------------------
    // Arquivos
    // ------------------------------------------------------------------

    carregar_arquivos: async function () {
        const resposta = await this.chamar('arquivos');
        this.estado.arquivos = Array.isArray(resposta.arquivos) ? resposta.arquivos : [];
        this.montar_seletor();
        const escolhido = this.estado.arquivo && this.estado.arquivos.some((item) => item.nome === this.estado.arquivo.nome)
            ? this.estado.arquivo.nome
            : this.arquivo_padrao();
        if (escolhido) {
            this.elemento('arquivo').value = escolhido;
            await this.abrir_arquivo(escolhido);
        } else {
            this.mostrar_info('');
        }
    },

    arquivo_padrao: function () {
        const atual = this.estado.arquivos.find((item) => item.nome === 'server.log');
        if (atual) {
            return atual.nome;
        }
        return this.estado.arquivos.length ? this.estado.arquivos[0].nome : null;
    },

    montar_seletor: function () {
        const seletor = this.elemento('arquivo');
        const grupos = {
            server: this.criar_grupo(this.textos.grupo_servidor),
            outro: this.criar_grupo(this.textos.grupo_outros),
            desempenho: this.criar_grupo(this.textos.grupo_desempenho)
        };
        const servidor = this.estado.arquivos.filter((item) => item.tipo === 'server');
        servidor.sort((a, b) => {
            if (a.atual !== b.atual) {
                return a.atual ? -1 : 1;
            }
            return String(b.data || '').localeCompare(String(a.data || ''));
        });
        const outros = this.estado.arquivos.filter((item) => item.tipo !== 'server');
        outros.sort((a, b) => a.nome.localeCompare(b.nome));

        servidor.concat(outros).forEach((item) => {
            const opcao = document.createElement('option');
            opcao.value = item.nome;
            opcao.textContent = this.rotulo_arquivo(item);
            (grupos[item.tipo] || grupos.outro).appendChild(opcao);
        });
        const fragmento = document.createDocumentFragment();
        [grupos.server, grupos.outro, grupos.desempenho].forEach((grupo) => {
            if (grupo.children.length) {
                fragmento.appendChild(grupo);
            }
        });
        seletor.replaceChildren(fragmento);
    },

    criar_grupo: function (rotulo) {
        const grupo = document.createElement('optgroup');
        grupo.label = rotulo;
        return grupo;
    },

    rotulo_arquivo: function (item) {
        const tamanho = this.formatar_tamanho(item.bytes);
        if (item.tipo === 'server') {
            if (item.atual) {
                return item.nome + ' (' + this.textos.hoje + ') · ' + tamanho;
            }
            return this.formatar_data(item.data) + ' · ' + tamanho;
        }
        return item.nome + ' · ' + tamanho;
    },

    abrir_arquivo: async function (nome) {
        const item = this.estado.arquivos.find((arquivo) => arquivo.nome === nome);
        if (!item) {
            return;
        }
        this.parar_acompanhamento();
        this.cancelar_busca();
        this.estado.arquivo = item;
        this.estado.total_linhas = 0;
        this.estado.paginas.clear();
        this.estado.pedidos.clear();
        this.estado.selecionada = -1;
        this.estado.resultados = [];
        this.estado.busca = null;
        this.estado.info = null;
        this.lista_principal.zerar_largura();
        this.estado.marcadores = new Set(this.ler_armazenado(this.chave_marcadores(item), []).filter(Number.isInteger));
        this.limpar_resumo();
        this.elemento('status-busca').textContent = '';
        this.atualizar_marcadores();
        this.lista_principal.atualizar();
        this.lista_resultados.atualizar();
        this.mostrar_info(this.textos.carregando);
        this.atualizar_botao_acompanhar();

        try {
            const info = await this.chamar('info', { arquivo: nome });
            if (this.estado.arquivo !== item) {
                return;
            }
            this.estado.total_linhas = info.total_linhas;
            this.estado.info = info;
            this.mostrar_info_arquivo();
            this.lista_principal.atualizar();
            this.lista_principal.ir_para(item.atual ? Math.max(0, info.total_linhas - 1) : 0, false);
            if (!this.elemento('painel="resumo"').hidden) {
                this.carregar_resumo();
            }
        } catch (erro) {
            if (this.estado.arquivo === item) {
                this.tratar_erro(erro);
            }
        }
    },

    // O server.log do dia troca de nome a meia-noite: os marcadores dele ficam presos ao dia
    chave_marcadores: function (item) {
        return item.atual && item.dia ? 'marcadores.' + item.nome + '.' + item.dia : 'marcadores.' + item.nome;
    },

    // O arquivo do dia cresce: qualquer resposta com um total maior atualiza a lista e o rodape
    crescer_total: function (total) {
        const antigo = this.estado.total_linhas;
        if (!(total > antigo)) {
            return;
        }
        // A ultima pagina veio pela metade (o arquivo ainda crescia): pede de novo com as linhas novas
        if (antigo % this.LINHAS_POR_PAGINA !== 0) {
            this.estado.paginas.delete(Math.floor((antigo - 1) / this.LINHAS_POR_PAGINA));
        }
        this.estado.total_linhas = total;
        if (this.estado.info) {
            this.estado.info.total_linhas = total;
        }
        this.mostrar_info_arquivo();
        this.lista_principal.atualizar();
    },

    mostrar_info_arquivo: function () {
        const info = this.estado.info;
        if (!info) {
            return;
        }
        const rotulo = info.total_linhas === 1 ? this.textos.linha_um : this.textos.linhas;
        this.mostrar_info(this.formatar_numero(info.total_linhas) + ' ' + rotulo + ' · ' + this.formatar_tamanho(info.bytes));
    },

    mostrar_info: function (texto) {
        this.elemento('info').textContent = texto || '';
    },

    // ------------------------------------------------------------------
    // Paginas de linhas
    // ------------------------------------------------------------------

    linha: function (numero) {
        const pagina = this.estado.paginas.get(Math.floor(numero / this.LINHAS_POR_PAGINA));
        return pagina ? pagina[numero % this.LINHAS_POR_PAGINA] : undefined;
    },

    pedir_linhas: function (inicio, fim) {
        const primeira = Math.floor(inicio / this.LINHAS_POR_PAGINA);
        const ultima = Math.floor(Math.max(inicio, fim - 1) / this.LINHAS_POR_PAGINA);
        for (let pagina = primeira; pagina <= ultima; pagina++) {
            this.carregar_pagina(pagina);
        }
    },

    carregar_pagina: async function (pagina) {
        const estado = this.estado;
        if (!estado.arquivo || estado.paginas.has(pagina) || estado.pedidos.has(pagina)) {
            return;
        }
        const arquivo = estado.arquivo;
        estado.pedidos.add(pagina);
        try {
            const resposta = await this.chamar('linhas', {
                arquivo: arquivo.nome,
                inicio: pagina * this.LINHAS_POR_PAGINA,
                quantidade: this.LINHAS_POR_PAGINA
            });
            if (estado.arquivo !== arquivo) {
                return;
            }
            // Antes de guardar: o crescimento descarta a pagina parcial antiga, nao a que acabou de chegar
            this.crescer_total(resposta.total_linhas);
            estado.paginas.set(pagina, resposta.linhas || []);
            while (estado.paginas.size > this.MAXIMO_PAGINAS_EM_CACHE) {
                estado.paginas.delete(estado.paginas.keys().next().value);
            }
            this.lista_principal.desenhar();
        } catch (erro) {
            this.tratar_erro(erro);
        } finally {
            estado.pedidos.delete(pagina);
        }
    },

    // ------------------------------------------------------------------
    // Listas virtuais (log e resultados)
    // ------------------------------------------------------------------

    montar_listas: function () {
        const principal = this.elemento('rolagem-principal');
        this.lista_principal = this.criar_lista_virtual({
            rolagem: principal,
            total: () => this.estado.total_linhas,
            item: (numero) => this.linha(numero),
            pedir: (inicio, fim) => this.pedir_linhas(inicio, fim),
            desenhar: (item, numero) => this.desenhar_linha(item, numero)
        });
        const resultados = this.elemento('rolagem-resultados');
        this.lista_resultados = this.criar_lista_virtual({
            rolagem: resultados,
            total: () => this.estado.resultados.length,
            item: (indice) => this.estado.resultados[indice],
            pedir: () => {},
            desenhar: (item, indice) => this.desenhar_resultado(item, indice)
        });
    },

    /**
     * Lista que so desenha as linhas visiveis. Acima de ALTURA_MAXIMA_ROLAGEM a barra
     * de rolagem passa a ser proporcional (o navegador nao aceita elementos tao altos).
     */
    criar_lista_virtual: function (opcoes) {
        const altura = this.ALTURA_LINHA;
        const maxima = this.ALTURA_MAXIMA_ROLAGEM;
        const rolagem = opcoes.rolagem;
        const espaco = rolagem.querySelector('[data-espaco]');
        const janela = rolagem.querySelector('[data-janela]');
        let largura_maxima = 0;
        const lista = {
            primeira: 0,
            zerar_largura: function () {
                largura_maxima = 0;
                janela.style.minWidth = '';
            },
            visiveis: function () {
                return Math.max(1, Math.ceil(rolagem.clientHeight / altura));
            },
            escalada: function () {
                return opcoes.total() * altura > maxima;
            },
            limite_rolagem: function () {
                return Math.max(0, espaco.offsetHeight - rolagem.clientHeight);
            },
            atualizar: function () {
                espaco.style.height = Math.min(opcoes.total() * altura, maxima) + 'px';
                lista.desenhar();
            },
            calcular_primeira: function () {
                const total = opcoes.total();
                const visiveis = lista.visiveis();
                if (!lista.escalada()) {
                    return Math.min(Math.floor(rolagem.scrollTop / altura), Math.max(0, total - 1));
                }
                const fracao = lista.limite_rolagem() ? Math.min(1, rolagem.scrollTop / lista.limite_rolagem()) : 0;
                return Math.round(fracao * Math.max(0, total - visiveis));
            },
            desenhar: function () {
                const total = opcoes.total();
                const primeira = total ? lista.calcular_primeira() : 0;
                const ultima = Math.min(total, primeira + lista.visiveis() + 1);
                lista.primeira = primeira;
                // O bloco nunca passa do fim do espaco: se passasse, a rolagem esticaria, o proximo
                // desenho encolheria o bloco e a tela ficaria tremendo no fim do arquivo
                const topo = lista.escalada() ? rolagem.scrollTop : primeira * altura;
                const limite = Math.max(0, espaco.offsetHeight - (ultima - primeira) * altura);
                janela.style.top = Math.min(topo, limite) + 'px';
                const fragmento = document.createDocumentFragment();
                let faltando = false;
                for (let numero = primeira; numero < ultima; numero++) {
                    const item = opcoes.item(numero);
                    if (item === undefined) {
                        faltando = true;
                    }
                    fragmento.appendChild(opcoes.desenhar(item, numero));
                }
                janela.replaceChildren(fragmento);
                // A largura so cresce: se encolhesse ao sair de uma linha longa, a barra horizontal
                // sumiria, a altura util mudaria e a tela redesenharia em outro ponto
                if (janela.scrollWidth > largura_maxima) {
                    largura_maxima = janela.scrollWidth;
                    janela.style.minWidth = 'max(100%, ' + largura_maxima + 'px)';
                }
                if (faltando) {
                    opcoes.pedir(primeira, ultima);
                }
            },
            ir_para: function (numero, centralizar) {
                const total = opcoes.total();
                if (!total) {
                    return;
                }
                const visiveis = lista.visiveis();
                const alvo = centralizar ? Math.max(0, numero - Math.floor(visiveis / 2)) : numero;
                if (!lista.escalada()) {
                    rolagem.scrollTop = alvo * altura;
                } else {
                    const fracao = Math.min(1, alvo / Math.max(1, total - visiveis));
                    rolagem.scrollTop = fracao * lista.limite_rolagem();
                }
                lista.desenhar();
            },
            garantir_visivel: function (numero) {
                const visiveis = lista.visiveis();
                if (numero < lista.primeira) {
                    lista.ir_para(numero, false);
                } else if (numero >= lista.primeira + visiveis - 1) {
                    lista.ir_para(Math.max(0, numero - visiveis + 2), false);
                } else {
                    lista.desenhar();
                }
            },
            no_fim: function () {
                return rolagem.scrollTop >= lista.limite_rolagem() - altura;
            }
        };
        let agendado = false;
        rolagem.addEventListener('scroll', () => {
            if (agendado) {
                return;
            }
            agendado = true;
            window.requestAnimationFrame(() => {
                agendado = false;
                lista.desenhar();
            });
        }, { passive: true });
        return lista;
    },

    desenhar_linha: function (item, numero) {
        const linha = document.createElement('div');
        linha.className = 'lv-linha';
        linha.dataset.linha = String(numero);
        const numero_elemento = document.createElement('span');
        numero_elemento.className = 'lv-numero';
        numero_elemento.textContent = String(numero + 1);
        const texto = document.createElement('span');
        texto.className = 'lv-texto';
        linha.appendChild(numero_elemento);
        linha.appendChild(texto);

        if (item === undefined) {
            linha.classList.add('lv-carregando');
            texto.textContent = '…';
            return linha;
        }
        if (item.n) {
            linha.classList.add('lv-nivel-' + item.n);
        }
        if (item.c) {
            linha.classList.add('lv-continuacao');
        }
        const cor = this.cor_destaque(item.t);
        if (cor) {
            linha.classList.add('lv-cor-' + cor);
        }
        if (this.estado.marcadores.has(numero)) {
            linha.classList.add('lv-marcada');
        }
        if (numero === this.estado.selecionada) {
            linha.classList.add('lv-selecionada');
        }
        this.preencher_texto(texto, item.t);
        return linha;
    },

    desenhar_resultado: function (item, indice) {
        const linha = document.createElement('div');
        linha.className = 'lv-linha lv-resultado';
        if (!item) {
            return linha;
        }
        linha.dataset.linha = String(item.l);
        linha.dataset.indice = String(indice);
        if (item.n) {
            linha.classList.add('lv-nivel-' + item.n);
        }
        if (item.l === this.estado.selecionada) {
            linha.classList.add('lv-selecionada');
        }
        if (this.estado.marcadores.has(item.l)) {
            linha.classList.add('lv-marcada');
        }
        const numero_elemento = document.createElement('span');
        numero_elemento.className = 'lv-numero';
        numero_elemento.textContent = String(item.l + 1);
        const texto = document.createElement('span');
        texto.className = 'lv-texto';
        this.preencher_texto(texto, item.t);
        linha.appendChild(numero_elemento);
        linha.appendChild(texto);
        return linha;
    },

    /** Escreve o texto marcando os trechos que casam com a busca atual (so textContent). */
    preencher_texto: function (elemento, texto) {
        const padrao = this.estado.busca && this.estado.busca.padrao;
        if (!padrao || !texto) {
            elemento.textContent = texto || '';
            return;
        }
        padrao.lastIndex = 0;
        let posicao = 0;
        let achado;
        let voltas = 0;
        const inicio = performance.now();
        // A regex roda so no comeco da linha (linha gigante com regex ruim trava a aba)
        const trecho = texto.length > this.TAMANHO_MAXIMO_DESTAQUE ? texto.slice(0, this.TAMANHO_MAXIMO_DESTAQUE) : texto;
        while ((achado = padrao.exec(trecho)) !== null && voltas < 200) {
            voltas++;
            if (performance.now() - inicio > this.TEMPO_MAXIMO_DESTAQUE_MS) {
                // Regex lenta no navegador: para de marcar nesta busca (o servidor ja achou as linhas)
                this.estado.busca.padrao = null;
                break;
            }
            if (achado[0].length === 0) {
                padrao.lastIndex++;
                continue;
            }
            if (achado.index > posicao) {
                elemento.appendChild(document.createTextNode(texto.slice(posicao, achado.index)));
            }
            const marca = document.createElement('mark');
            marca.className = 'lv-achado';
            marca.textContent = achado[0];
            elemento.appendChild(marca);
            posicao = achado.index + achado[0].length;
        }
        if (posicao < texto.length) {
            elemento.appendChild(document.createTextNode(texto.slice(posicao)));
        }
    },

    // ------------------------------------------------------------------
    // Selecao e navegacao
    // ------------------------------------------------------------------

    selecionar: function (numero, centralizar) {
        const total = this.estado.total_linhas;
        if (!total) {
            return;
        }
        const alvo = Math.max(0, Math.min(total - 1, numero));
        this.estado.selecionada = alvo;
        if (centralizar) {
            this.lista_principal.ir_para(alvo, true);
        } else {
            this.lista_principal.garantir_visivel(alvo);
        }
        this.lista_resultados.desenhar();
    },

    ir_para_linha_digitada: function () {
        const campo = this.elemento('ir-linha');
        const numero = parseInt(campo.value, 10);
        if (isNaN(numero) || numero < 1 || numero > this.estado.total_linhas) {
            FLUIGC.toast({ title: '', message: this.textos.linha_inexistente, type: 'warning' });
            return;
        }
        this.selecionar(numero - 1, true);
        this.elemento('rolagem-principal').focus();
    },

    tratar_teclado: function (evento) {
        if (evento.ctrlKey || evento.metaKey || evento.altKey) {
            return;
        }
        const visiveis = this.lista_principal.visiveis();
        const atual = this.estado.selecionada < 0 ? this.lista_principal.primeira : this.estado.selecionada;
        const acoes = {
            'ArrowDown': () => this.selecionar(atual + 1, false),
            'ArrowUp': () => this.selecionar(atual - 1, false),
            'PageDown': () => this.selecionar(atual + visiveis - 1, false),
            'PageUp': () => this.selecionar(atual - visiveis + 1, false),
            'Home': () => this.selecionar(0, false),
            'End': () => this.selecionar(this.estado.total_linhas - 1, false),
            'm': () => this.alternar_marcador(atual),
            ']': () => this.navegar_marcador(1),
            '[': () => this.navegar_marcador(-1),
            'n': () => this.navegar_resultado(evento.shiftKey ? -1 : 1),
            'f': () => this.alternar_acompanhamento(),
            'g': () => this.elemento('ir-linha').focus(),
            '/': () => this.elemento('termo').focus()
        };
        // Com Caps Lock a tecla vem maiuscula: n com Shift volta, as outras valem igual
        const tecla = evento.key.length === 1 ? evento.key.toLowerCase() : evento.key;
        const acao = acoes[tecla];
        if (acao) {
            evento.preventDefault();
            acao();
        }
    },

    // ------------------------------------------------------------------
    // Marcadores
    // ------------------------------------------------------------------

    alternar_marcador: function (numero) {
        if (numero < 0 || numero >= this.estado.total_linhas) {
            return;
        }
        if (this.estado.marcadores.has(numero)) {
            this.estado.marcadores.delete(numero);
        } else {
            this.estado.marcadores.add(numero);
        }
        this.salvar_marcadores();
        this.atualizar_marcadores();
        this.lista_principal.desenhar();
        this.lista_resultados.desenhar();
    },

    navegar_marcador: function (direcao) {
        const ordenados = Array.from(this.estado.marcadores).sort((a, b) => a - b);
        if (!ordenados.length) {
            return;
        }
        const atual = this.estado.selecionada;
        const proximo = direcao > 0
            ? ordenados.find((numero) => numero > atual)
            : ordenados.slice().reverse().find((numero) => numero < atual);
        const alvo = proximo !== undefined ? proximo : (direcao > 0 ? ordenados[0] : ordenados[ordenados.length - 1]);
        this.selecionar(alvo, true);
    },

    salvar_marcadores: function () {
        if (this.estado.arquivo) {
            this.gravar_armazenado(this.chave_marcadores(this.estado.arquivo), Array.from(this.estado.marcadores));
        }
    },

    atualizar_marcadores: function () {
        const ordenados = Array.from(this.estado.marcadores).sort((a, b) => a - b);
        this.elemento('contador-marcadores').textContent = String(ordenados.length);
        const lista = this.elemento('lista-marcadores');
        const fragmento = document.createDocumentFragment();
        if (!ordenados.length) {
            const vazio = document.createElement('li');
            vazio.className = 'lv-vazio';
            vazio.textContent = this.textos.sem_marcadores;
            fragmento.appendChild(vazio);
        }
        ordenados.forEach((numero) => {
            const item = document.createElement('li');
            const ir = document.createElement('button');
            ir.type = 'button';
            ir.className = 'btn btn-link btn-sm lv-ir-marcador';
            ir.dataset.acao = 'ir_marcador';
            ir.dataset.linha = String(numero);
            const linha = this.linha(numero);
            ir.textContent = this.textos.linha + ' ' + (numero + 1) + (linha ? ': ' + linha.t.slice(0, 120) : '');
            const remover = document.createElement('button');
            remover.type = 'button';
            remover.className = 'btn btn-link btn-sm';
            remover.dataset.acao = 'remover_marcador';
            remover.dataset.linha = String(numero);
            remover.setAttribute('aria-label', this.textos.remover + ' ' + (numero + 1));
            remover.textContent = '×';
            item.appendChild(ir);
            item.appendChild(remover);
            fragmento.appendChild(item);
        });
        lista.replaceChildren(fragmento);
    },

    // ------------------------------------------------------------------
    // Destaques (linha inteira colorida quando casa com a regra)
    // ------------------------------------------------------------------

    compilar_destaques: function () {
        return this.estado.destaques.map((regra) => {
            try {
                const fonte = regra.regex ? regra.texto : this.escapar_regex(regra.texto);
                return { cor: regra.cor, padrao: new RegExp(fonte, 'i'), regex: regra.regex, origem: regra };
            } catch (erro) {
                return null;
            }
        }).filter((regra) => regra !== null);
    },

    cor_destaque: function (texto) {
        if (!texto || !this.destaques_compilados.length) {
            return null;
        }
        const trecho = texto.length > this.TAMANHO_MAXIMO_DESTAQUE ? texto.slice(0, this.TAMANHO_MAXIMO_DESTAQUE) : texto;
        for (let i = 0; i < this.destaques_compilados.length; i++) {
            const regra = this.destaques_compilados[i];
            const inicio = performance.now();
            const achou = regra.padrao.test(trecho);
            if (regra.regex && performance.now() - inicio > this.TEMPO_MAXIMO_DESTAQUE_MS) {
                this.desligar_destaque(regra.origem);
                return null;
            }
            if (achou) {
                return regra.cor;
            }
        }
        return null;
    },

    desligar_destaque: function (origem) {
        this.estado.destaques = this.estado.destaques.filter((regra) => regra !== origem);
        this.gravar_armazenado('destaques', this.estado.destaques);
        this.destaques_compilados = this.compilar_destaques();
        this.avisar(this.textos.destaque_lento);
        // Redesenha depois: esta chamada acontece no meio do desenho das linhas
        window.setTimeout(() => this.destaques_alterados(), 0);
    },

    adicionar_destaque: function () {
        const campo = this.elemento('destaque-texto');
        const texto = campo.value.trim();
        if (!texto) {
            return;
        }
        const regex = this.elemento('destaque-regex').checked;
        if (regex) {
            try {
                new RegExp(texto);
            } catch (erro) {
                FLUIGC.toast({ title: '', message: this.textos.regex_invalida, type: 'warning' });
                return;
            }
        }
        const cor = String(this.elemento('destaque-cor').value || '1');
        this.estado.destaques.push({ texto: texto, regex: regex, cor: cor });
        campo.value = '';
        this.destaques_alterados();
    },

    remover_destaque: function (indice) {
        this.estado.destaques.splice(indice, 1);
        this.destaques_alterados();
    },

    destaques_alterados: function () {
        this.gravar_armazenado('destaques', this.estado.destaques);
        this.destaques_compilados = this.compilar_destaques();
        this.atualizar_lista_destaques();
        this.lista_principal.desenhar();
    },

    atualizar_lista_destaques: function () {
        const lista = this.elemento('lista-destaques');
        const fragmento = document.createDocumentFragment();
        if (!this.estado.destaques.length) {
            const vazio = document.createElement('li');
            vazio.className = 'lv-vazio';
            vazio.textContent = this.textos.sem_destaques;
            fragmento.appendChild(vazio);
        }
        this.estado.destaques.forEach((regra, indice) => {
            const item = document.createElement('li');
            const amostra = document.createElement('span');
            amostra.className = 'lv-amostra lv-cor-' + regra.cor;
            const opcao = this.elemento('destaque-cor').querySelector('option[value="' + regra.cor + '"]');
            amostra.setAttribute('aria-label', opcao ? opcao.textContent : this.textos.cor + ' ' + regra.cor);
            const texto = document.createElement('code');
            texto.textContent = regra.texto + (regra.regex ? '  (regex)' : '');
            const remover = document.createElement('button');
            remover.type = 'button';
            remover.className = 'btn btn-link btn-sm';
            remover.dataset.acao = 'remover_destaque';
            remover.dataset.indice = String(indice);
            remover.setAttribute('aria-label', this.textos.remover);
            remover.textContent = '×';
            item.appendChild(amostra);
            item.appendChild(texto);
            item.appendChild(remover);
            fragmento.appendChild(item);
        });
        lista.replaceChildren(fragmento);
    },

    // ------------------------------------------------------------------
    // Busca
    // ------------------------------------------------------------------

    buscar: async function () {
        if (!this.estado.arquivo) {
            return;
        }
        this.cancelar_busca();
        const criterio = this.criterio_da_busca();
        if (!criterio.termo && !criterio.niveis.length && !criterio.de && !criterio.ate) {
            this.elemento('status-busca').textContent = this.textos.busca_sem_criterio;
            return;
        }
        const parametros = Object.assign(this.parametros_do_criterio(criterio), {
            arquivo: this.estado.arquivo.nome,
            limite: this.RESULTADOS_POR_PEDIDO
        });
        const sequencia = ++this.estado.sequencia_busca;
        this.estado.busca = { padrao: this.padrao_da_busca(criterio.termo, criterio.regex, criterio.maiusculas) };
        this.estado.resultados = [];
        this.lista_resultados.atualizar();
        this.lista_principal.desenhar();
        this.estado_busca(true);

        let proxima = 0;
        let varridas = 0;
        let ignoradas = 0;
        let motivo = 'fim';
        try {
            while (proxima >= 0) {
                parametros.inicio = proxima;
                const resposta = await this.chamar('busca', parametros);
                if (sequencia !== this.estado.sequencia_busca) {
                    return;
                }
                Array.prototype.push.apply(this.estado.resultados, resposta.resultados || []);
                varridas += resposta.linhas_varridas || 0;
                ignoradas += resposta.linhas_ignoradas || 0;
                proxima = resposta.proxima_linha;
                // Nivel e horario da entrada em que o pedido parou: a continuacao seguinte herda
                parametros.estado_nivel = resposta.estado_nivel;
                parametros.estado_minuto = resposta.estado_minuto;
                this.crescer_total(resposta.total_linhas);
                this.lista_resultados.atualizar();
                this.mostrar_progresso_busca(varridas, resposta.total_linhas);
                if (this.estado.resultados.length >= this.MAXIMO_RESULTADOS) {
                    this.estado.resultados.length = this.MAXIMO_RESULTADOS;
                    motivo = 'limite';
                    break;
                }
            }
        } catch (erro) {
            if (sequencia !== this.estado.sequencia_busca) {
                return;
            }
            if (erro && erro.codigo === 'regex_invalida') {
                this.elemento('status-busca').textContent = this.textos.regex_invalida + (erro.detalhe ? ': ' + erro.detalhe : '');
            } else {
                this.elemento('status-busca').textContent = this.texto_resultados();
                this.tratar_erro(erro);
            }
            this.estado_busca(false);
            return;
        }
        if (sequencia !== this.estado.sequencia_busca) {
            return;
        }
        this.estado_busca(false);
        let texto = this.texto_resultados() + ' · ' + (motivo === 'limite' ? this.textos.busca_limite : this.textos.busca_fim);
        if (ignoradas) {
            texto += ' · ' + this.formatar_texto(this.textos.rastreio_ignoradas, { total: this.formatar_numero(ignoradas) });
        }
        this.elemento('status-busca').textContent = texto;
    },

    texto_resultados: function () {
        const quantidade = this.estado.resultados.length;
        return this.formatar_numero(quantidade) + ' ' + (quantidade === 1 ? this.textos.resultado : this.textos.resultados);
    },

    criterio_da_busca: function () {
        return {
            termo: this.elemento('termo').value,
            regex: this.elemento('regex').checked,
            maiusculas: this.elemento('maiusculas').checked,
            niveis: Array.from(this.raiz.querySelectorAll('[data-nivel]:checked')).map((caixa) => caixa.value),
            de: this.elemento('de').value,
            ate: this.elemento('ate').value
        };
    },

    preencher_busca: function (criterio) {
        this.elemento('termo').value = criterio.termo;
        this.elemento('regex').checked = criterio.regex;
        this.elemento('maiusculas').checked = criterio.maiusculas;
        this.raiz.querySelectorAll('[data-nivel]').forEach((caixa) => {
            caixa.checked = criterio.niveis.indexOf(caixa.value) >= 0;
        });
        this.elemento('de').value = criterio.de;
        this.elemento('ate').value = criterio.ate;
    },

    parametros_do_criterio: function (criterio) {
        return {
            termo: criterio.termo,
            regex: criterio.regex ? 1 : '',
            maiusculas: criterio.maiusculas ? 1 : '',
            // TRACE nao tem caixa propria: vai junto com DEBUG
            niveis: criterio.niveis.concat(criterio.niveis.indexOf('DEBUG') >= 0 ? ['TRACE'] : []).join(','),
            de: criterio.de,
            ate: criterio.ate
        };
    },

    cancelar_busca: function () {
        if (this.elemento('botao-buscar').disabled) {
            this.estado.sequencia_busca++;
            this.estado_busca(false);
            this.elemento('status-busca').textContent = this.texto_resultados() + ' · ' + this.textos.busca_parada;
        }
    },

    estado_busca: function (ativa) {
        this.elemento('botao-buscar').disabled = ativa;
        this.raiz.querySelector('[data-acao="parar_busca"]').disabled = !ativa;
    },

    mostrar_progresso_busca: function (varridas, total) {
        const percentual = total ? Math.min(100, Math.round((varridas / total) * 100)) : 100;
        this.elemento('status-busca').textContent = this.textos.buscando + ' ' + percentual + '% · ' + this.texto_resultados();
    },

    /** Mesma busca no navegador, so para marcar o trecho achado. Regex invalida aqui so desliga a marca. */
    padrao_da_busca: function (termo, regex, maiusculas) {
        if (!termo) {
            return null;
        }
        try {
            return new RegExp(regex ? termo : this.escapar_regex(termo), maiusculas ? 'g' : 'gi');
        } catch (erro) {
            return null;
        }
    },

    navegar_resultado: function (direcao) {
        const resultados = this.estado.resultados;
        if (!resultados.length) {
            return;
        }
        const atual = this.estado.selecionada;
        let indice = -1;
        if (direcao > 0) {
            indice = resultados.findIndex((item) => item.l > atual);
            if (indice < 0) {
                indice = 0;
            }
        } else {
            for (let i = resultados.length - 1; i >= 0; i--) {
                if (resultados[i].l < atual) {
                    indice = i;
                    break;
                }
            }
            if (indice < 0) {
                indice = resultados.length - 1;
            }
        }
        this.selecionar(resultados[indice].l, true);
        this.lista_resultados.garantir_visivel(indice);
    },

    // ------------------------------------------------------------------
    // Resumo: linha do tempo de ERROR/WARN e mensagens agrupadas
    // ------------------------------------------------------------------

    limpar_resumo: function () {
        this.estado.sequencia_resumo++;
        this.estado.resumo = null;
        this.elemento('resumo-status').textContent = '';
        this.elemento('linha-tempo-area').hidden = true;
        this.elemento('tabela-grupos').hidden = true;
        this.elemento('linha-tempo').replaceChildren();
        this.elemento('grupos').replaceChildren();
        this.esconder_dica_barra();
    },

    // O servidor responde em partes (prazo por pedido) e continua de onde parou
    carregar_resumo: async function () {
        if (!this.estado.arquivo) {
            return;
        }
        const arquivo = this.estado.arquivo;
        const sequencia = ++this.estado.sequencia_resumo;
        const status = this.elemento('resumo-status');
        status.textContent = this.textos.analisando;
        try {
            let resposta = null;
            do {
                resposta = await this.chamar('resumo', { arquivo: arquivo.nome });
                if (sequencia !== this.estado.sequencia_resumo || this.estado.arquivo !== arquivo) {
                    return;
                }
                this.crescer_total(resposta.total_linhas);
                const percentual = resposta.total_linhas
                    ? Math.min(99, Math.floor(resposta.linhas_processadas * 100 / resposta.total_linhas))
                    : 0;
                status.textContent = this.textos.analisando + ' ' + percentual + '%';
            } while (!resposta.completo);
            this.estado.resumo = resposta;
            this.desenhar_resumo();
        } catch (erro) {
            if (sequencia === this.estado.sequencia_resumo) {
                status.textContent = '';
                this.tratar_erro(erro);
            }
        }
    },

    desenhar_resumo: function () {
        const resumo = this.estado.resumo;
        const status = this.elemento('resumo-status');
        if (!resumo.total_erros && !resumo.total_avisos) {
            status.textContent = this.textos.sem_ocorrencias;
            this.elemento('linha-tempo-area').hidden = true;
            this.elemento('tabela-grupos').hidden = true;
            return;
        }
        let texto = this.formatar_numero(resumo.total_erros) + ' ERROR · '
            + this.formatar_numero(resumo.total_avisos) + ' WARN · '
            + this.formatar_numero(resumo.quantidade_grupos) + ' ' + this.textos.grupos_rotulo;
        if (resumo.entradas_fora_dos_grupos) {
            texto += ' · ' + this.formatar_numero(resumo.entradas_fora_dos_grupos) + ' ' + this.textos.fora_dos_grupos;
        }
        status.textContent = texto;
        this.desenhar_linha_do_tempo(resumo);
        this.desenhar_grupos(resumo.grupos || []);
    },

    desenhar_linha_do_tempo: function (resumo) {
        const area = this.elemento('linha-tempo-area');
        const intervalos = resumo.linha_do_tempo || [];
        const com_ocorrencia = intervalos.filter((item) => item.e + item.w > 0);
        if (!com_ocorrencia.length) {
            area.hidden = true;
            return;
        }
        const minutos = resumo.minutos_por_intervalo || 10;
        const quantidade = Math.round(24 * 60 / minutos);
        const maximo = Math.max.apply(null, com_ocorrencia.map((item) => item.e + item.w));
        const por_indice = new Map(intervalos.map((item) => [item.i, item]));
        const fragmento = document.createDocumentFragment();

        for (let i = 0; i < quantidade; i++) {
            const item = por_indice.get(i);
            const total = item ? item.e + item.w : 0;
            if (!total) {
                const vazio = document.createElement('span');
                vazio.className = 'lv-intervalo';
                fragmento.appendChild(vazio);
                continue;
            }
            const barra = document.createElement('button');
            barra.type = 'button';
            barra.className = 'lv-intervalo lv-intervalo-barra';
            barra.dataset.acao = 'ir_linha';
            barra.dataset.linha = String(item.l);
            const rotulo = this.formatar_minuto(i * minutos) + ' - ' + this.formatar_minuto((i + 1) * minutos)
                + ': ' + this.formatar_numero(item.e) + ' ERROR, ' + this.formatar_numero(item.w) + ' WARN';
            barra.setAttribute('aria-label', rotulo);
            barra.dataset.dica = rotulo;
            // Altura proporcional ao total; a pilha fica com o erro na base
            const pilha = document.createElement('span');
            pilha.className = 'lv-pilha';
            pilha.style.height = Math.max(4, Math.round(total * 100 / maximo)) + '%';
            if (item.e) {
                const erro = document.createElement('span');
                erro.className = 'lv-segmento lv-serie-erro';
                erro.style.flexGrow = String(item.e);
                pilha.appendChild(erro);
            }
            if (item.w) {
                const aviso = document.createElement('span');
                aviso.className = 'lv-segmento lv-serie-aviso';
                aviso.style.flexGrow = String(item.w);
                pilha.appendChild(aviso);
            }
            barra.appendChild(pilha);
            fragmento.appendChild(barra);
        }
        this.elemento('linha-tempo').replaceChildren(fragmento);

        const eixo = document.createDocumentFragment();
        for (let hora = 0; hora < 24; hora += 3) {
            const marca = document.createElement('span');
            marca.className = 'lv-eixo-marca';
            marca.style.left = (hora * 60 / (24 * 60) * 100) + '%';
            marca.textContent = this.formatar_minuto(hora * 60);
            eixo.appendChild(marca);
        }
        this.elemento('eixo').replaceChildren(eixo);
        area.hidden = false;
    },

    desenhar_grupos: function (grupos) {
        const fragmento = document.createDocumentFragment();
        grupos.forEach((grupo, indice) => {
            const linha = document.createElement('tr');

            const nivel = document.createElement('td');
            const selo = document.createElement('span');
            selo.className = 'label ' + (grupo.nivel === 'ERROR' ? 'label-danger' : 'label-warning');
            selo.textContent = grupo.nivel;
            nivel.appendChild(selo);

            const total = document.createElement('td');
            total.className = 'lv-coluna-numero';
            total.textContent = this.formatar_numero(grupo.total);

            const mensagem = document.createElement('td');
            mensagem.className = 'lv-coluna-mensagem';
            const botao = document.createElement('button');
            botao.type = 'button';
            botao.className = 'btn btn-link btn-sm lv-mensagem-grupo';
            botao.dataset.acao = 'buscar_grupo';
            botao.dataset.indice = String(indice);
            botao.title = this.textos.buscar_ocorrencias;
            const categoria = document.createElement('span');
            categoria.className = 'lv-categoria';
            categoria.textContent = '[' + grupo.categoria + '] ';
            botao.appendChild(categoria);
            botao.appendChild(document.createTextNode(grupo.mensagem));
            mensagem.appendChild(botao);

            linha.appendChild(nivel);
            linha.appendChild(total);
            linha.appendChild(mensagem);
            linha.appendChild(this.celula_hora(grupo.primeiro_minuto, grupo.primeira_linha, this.textos.ir_primeira));
            linha.appendChild(this.celula_hora(grupo.ultimo_minuto, grupo.ultima_linha, this.textos.ir_ultima));

            const acoes = document.createElement('td');
            const rastrear = document.createElement('button');
            rastrear.type = 'button';
            rastrear.className = 'btn btn-link btn-sm';
            rastrear.dataset.acao = 'rastrear_grupo';
            rastrear.dataset.indice = String(indice);
            rastrear.title = this.textos.rastrear_grupo;
            rastrear.setAttribute('aria-label', this.textos.rastrear_grupo);
            const icone = document.createElement('i');
            icone.className = 'flaticon flaticon-calendar icon-sm';
            icone.setAttribute('aria-hidden', 'true');
            rastrear.appendChild(icone);
            acoes.appendChild(rastrear);
            linha.appendChild(acoes);
            fragmento.appendChild(linha);
        });
        this.elemento('grupos').replaceChildren(fragmento);
        this.elemento('tabela-grupos').hidden = !grupos.length;
    },

    // Com arquivo, o botao abre aquele arquivo antes de ir para a linha
    celula_hora: function (minuto, linha, dica, arquivo) {
        const celula = document.createElement('td');
        const botao = document.createElement('button');
        botao.type = 'button';
        botao.className = 'btn btn-link btn-sm';
        botao.dataset.acao = arquivo ? 'abrir_dia' : 'ir_linha';
        if (arquivo) {
            botao.dataset.arquivo = arquivo;
        }
        botao.dataset.linha = String(linha);
        botao.title = dica + ' (' + this.textos.linha.toLowerCase() + ' ' + (linha + 1) + ')';
        botao.textContent = minuto >= 0 ? this.formatar_minuto(minuto) : String(linha + 1);
        celula.appendChild(botao);
        return celula;
    },

    // Busca comum (sem regex), diferenciando maiusculas, so no nivel do grupo
    buscar_grupo: function (indice) {
        if (this.preencher_busca_do_grupo(indice)) {
            this.buscar();
        }
    },

    rastrear_grupo: function (indice) {
        if (this.preencher_busca_do_grupo(indice)) {
            this.rastrear();
        }
    },

    preencher_busca_do_grupo: function (indice) {
        const grupo = this.estado.resumo && this.estado.resumo.grupos[indice];
        if (!grupo) {
            return false;
        }
        this.preencher_busca({
            termo: grupo.chave_busca,
            regex: false,
            maiusculas: true,
            niveis: [grupo.nivel],
            de: '',
            ate: ''
        });
        return true;
    },

    // Serve aos dois graficos: a dica e a do proprio figure da barra
    mostrar_dica_barra: function (barra) {
        const area = barra.closest('figure');
        const dica = area && area.querySelector('[role="tooltip"]');
        if (!dica) {
            return;
        }
        dica.textContent = barra.dataset.dica;
        dica.hidden = false;
        const caixa_area = area.getBoundingClientRect();
        const caixa_barra = barra.getBoundingClientRect();
        const centro = caixa_barra.left + caixa_barra.width / 2 - caixa_area.left;
        const largura = dica.offsetWidth;
        const esquerda = Math.max(0, Math.min(caixa_area.width - largura, centro - largura / 2));
        dica.style.left = esquerda + 'px';
    },

    esconder_dica_barra: function () {
        this.raiz.querySelectorAll('.lv-dica-barra').forEach((dica) => {
            dica.hidden = true;
        });
    },

    formatar_minuto: function (minuto) {
        const hora = Math.floor(minuto / 60) % 24;
        const resto = minuto % 60;
        return (minuto >= 24 * 60 ? '24' : String(hora).padStart(2, '0')) + ':' + String(resto).padStart(2, '0');
    },

    // ------------------------------------------------------------------
    // Rastreio: a busca contada nos server.log de varios dias
    // ------------------------------------------------------------------

    // Os server.log do periodo, do mais antigo para o mais novo. O periodo conta do dia mais novo.
    arquivos_do_periodo: function (dias) {
        const servidor = this.estado.arquivos.filter((item) => item.tipo === 'server' && item.dia);
        servidor.sort((a, b) => a.dia.localeCompare(b.dia) || (a.atual ? 1 : 0) - (b.atual ? 1 : 0));
        if (!dias || !servidor.length) {
            return servidor;
        }
        const limite = this.somar_dias(servidor[servidor.length - 1].dia, 1 - dias);
        return servidor.filter((item) => item.dia >= limite);
    },

    somar_dias: function (dia, quantidade) {
        const partes = String(dia).split('-').map(Number);
        return new Date(Date.UTC(partes[0], partes[1] - 1, partes[2] + quantidade)).toISOString().slice(0, 10);
    },

    // Um arquivo por vez, cada um em pedidos curtos ate completar: nao segura o servidor
    rastrear: async function () {
        const criterio = this.criterio_da_busca();
        this.cancelar_rastreio(true);
        this.abrir_painel('rastreio');
        this.mostrar_criterio_rastreio(criterio);
        const status = this.elemento('rastreio-status');
        if (!criterio.termo && !criterio.niveis.length) {
            this.estado.rastreio = null;
            this.desenhar_rastreio();
            status.textContent = this.textos.rastreio_sem_criterio;
            return;
        }
        const sequencia = ++this.estado.sequencia_rastreio;
        this.estado_rastreio(true);
        status.textContent = this.textos.carregando;
        try {
            // A lista pode ter mudado desde a abertura (o server.log gira a meia-noite)
            const lista = await this.chamar('arquivos');
            if (sequencia !== this.estado.sequencia_rastreio) {
                return;
            }
            this.atualizar_lista_arquivos(lista.arquivos);

            const arquivos = this.arquivos_do_periodo(Number(this.elemento('periodo').value));
            this.estado.rastreio = { criterio: criterio, arquivos: arquivos, contagens: [] };
            this.desenhar_rastreio();
            if (!arquivos.length) {
                this.estado_rastreio(false);
                status.textContent = this.textos.rastreio_sem_arquivos;
                return;
            }
            const parametros = this.parametros_do_criterio(criterio);
            for (let i = 0; i < arquivos.length; i++) {
                const item = arquivos[i];
                let resposta = null;
                do {
                    const percentual = resposta && resposta.bytes
                        ? Math.min(99, Math.floor(resposta.bytes_processados * 100 / resposta.bytes))
                        : 0;
                    status.textContent = this.formatar_texto(this.textos.rastreio_progresso, {
                        atual: i + 1,
                        total: arquivos.length,
                        dia: this.formatar_dia_curto(item.dia)
                    }) + ' ' + percentual + '%';
                    resposta = await this.chamar('contagem', Object.assign({ arquivo: item.nome }, parametros));
                    if (sequencia !== this.estado.sequencia_rastreio) {
                        return;
                    }
                } while (!resposta.completo);
                this.estado.rastreio.contagens.push(Object.assign({ item: item }, resposta));
                this.desenhar_rastreio();
            }
        } catch (erro) {
            if (sequencia !== this.estado.sequencia_rastreio) {
                return;
            }
            this.estado_rastreio(false);
            if (erro && erro.codigo === 'regex_invalida') {
                status.textContent = this.textos.regex_invalida + (erro.detalhe ? ': ' + erro.detalhe : '');
            } else if (erro && erro.status === 400 && erro.codigo === 'arquivo_invalido') {
                // O arquivo sumiu da pasta durante o rastreio: mostra o que ja foi contado
                status.textContent = this.texto_rastreio();
            } else {
                status.textContent = '';
                this.tratar_erro(erro);
            }
            return;
        }
        this.estado_rastreio(false);
        status.textContent = this.texto_rastreio();
    },

    // silencioso: so cancela, sem escrever "parado" (usado antes de um rastreio novo)
    cancelar_rastreio: function (silencioso) {
        if (!this.raiz.querySelector('[data-acao="parar_rastreio"]').disabled) {
            this.estado.sequencia_rastreio++;
            this.estado_rastreio(false);
            if (!silencioso) {
                const resumo = this.estado.rastreio && this.estado.rastreio.contagens.length ? this.texto_rastreio() + ' · ' : '';
                this.elemento('rastreio-status').textContent = resumo + this.textos.rastreio_parado;
            }
        }
    },

    estado_rastreio: function (ativo) {
        this.raiz.querySelectorAll('[data-acao="rastrear"]').forEach((botao) => {
            botao.disabled = ativo;
        });
        this.raiz.querySelector('[data-acao="parar_rastreio"]').disabled = !ativo;
    },

    // Botao Atualizar lista: so reabre se o arquivo aberto sumiu ou foi trocado (rotacao)
    recarregar_lista: async function () {
        try {
            const lista = await this.chamar('arquivos');
            const aberto = this.estado.arquivo;
            this.atualizar_lista_arquivos(lista.arquivos);
            const novo = aberto && this.estado.arquivos.find((item) => item.nome === aberto.nome);
            if (!novo) {
                const padrao = this.arquivo_padrao();
                if (padrao) {
                    this.elemento('arquivo').value = padrao;
                    await this.abrir_arquivo(padrao);
                }
                return;
            }
            if (novo.dia !== aberto.dia) {
                await this.abrir_arquivo(novo.nome);
            } else {
                // Mesmo arquivo: guarda os dados novos (tamanho) sem perder a posicao
                this.estado.arquivo = novo;
            }
        } catch (erro) {
            this.tratar_erro(erro);
        }
    },

    // Troca a lista de arquivos sem reabrir o arquivo aberto
    atualizar_lista_arquivos: function (arquivos) {
        if (!Array.isArray(arquivos)) {
            return;
        }
        this.estado.arquivos = arquivos;
        const aberto = this.estado.arquivo && this.estado.arquivo.nome;
        this.montar_seletor();
        if (aberto && arquivos.some((item) => item.nome === aberto)) {
            this.elemento('arquivo').value = aberto;
        }
    },

    mostrar_criterio_rastreio: function (criterio) {
        const partes = [];
        if (criterio.termo) {
            partes.push('"' + criterio.termo + '"' + (criterio.regex ? ' (regex)' : '') + (criterio.maiusculas ? ' (' + this.textos.maiusculas + ')' : ''));
        }
        partes.push(criterio.niveis.length ? criterio.niveis.join(', ') : this.textos.todos_niveis);
        if (criterio.de || criterio.ate) {
            partes.push((criterio.de || '00:00') + ' - ' + (criterio.ate || '23:59'));
        }
        this.elemento('rastreio-criterio').textContent = this.textos.criterio + ': ' + partes.join(' · ');
    },

    texto_rastreio: function () {
        const contagens = this.estado.rastreio ? this.estado.rastreio.contagens : [];
        const com_ocorrencia = contagens.filter((contagem) => contagem.total > 0);
        const dias = new Set(contagens.map((contagem) => contagem.item.dia));
        const dias_com_ocorrencia = new Set(com_ocorrencia.map((contagem) => contagem.item.dia));
        const ignoradas = contagens.reduce((soma, contagem) => soma + (contagem.linhas_ignoradas || 0), 0);
        let texto;
        if (!com_ocorrencia.length) {
            texto = this.formatar_texto(this.textos.rastreio_nenhuma, { arquivos: this.formatar_numero(dias.size) });
        } else {
            const total = com_ocorrencia.reduce((soma, contagem) => soma + contagem.total, 0);
            const primeira = com_ocorrencia[0];
            const ultima = com_ocorrencia[com_ocorrencia.length - 1];
            texto = this.formatar_texto(total === 1 ? this.textos.rastreio_resumo_um : this.textos.rastreio_resumo, {
                total: this.formatar_numero(total),
                dias: this.formatar_numero(dias_com_ocorrencia.size),
                arquivos: this.formatar_numero(dias.size)
            });
            texto += ' · ' + this.formatar_texto(this.textos.rastreio_primeira, {
                quando: this.formatar_quando(primeira.item.dia, primeira.primeiro_minuto)
            });
            texto += ' · ' + this.formatar_texto(this.textos.rastreio_ultima, {
                quando: this.formatar_quando(ultima.item.dia, ultima.ultimo_minuto)
            });
        }
        if (ignoradas) {
            texto += ' · ' + this.formatar_texto(this.textos.rastreio_ignoradas, { total: this.formatar_numero(ignoradas) });
        }
        return texto;
    },

    formatar_quando: function (dia, minuto) {
        return this.formatar_dia_curto(dia) + (minuto >= 0 ? ' ' + this.formatar_minuto(minuto) : '');
    },

    desenhar_rastreio: function () {
        const rastreio = this.estado.rastreio;
        const contagens = rastreio ? rastreio.contagens : [];
        const area = this.elemento('dias-area');
        const tabela = this.elemento('tabela-dias');
        this.esconder_dica_barra();
        if (!contagens.length) {
            area.hidden = true;
            tabela.hidden = true;
            this.elemento('dias').replaceChildren();
            this.elemento('eixo-dias').replaceChildren();
            this.elemento('linhas-dias').replaceChildren();
            return;
        }
        this.desenhar_grafico_dias(rastreio);
        this.desenhar_tabela_dias(contagens);
    },

    // Uma posicao por dia do calendario: dia sem arquivo fica vazio, dia sem ocorrencia so com a base
    desenhar_grafico_dias: function (rastreio) {
        const por_dia = new Map();
        rastreio.contagens.forEach((contagem) => {
            const dia = por_dia.get(contagem.item.dia) || { total: 0, contagem: null };
            dia.total += contagem.total;
            if (!dia.contagem || (!dia.contagem.total && contagem.total)) {
                dia.contagem = contagem;
            }
            por_dia.set(contagem.item.dia, dia);
        });
        const primeiro = rastreio.arquivos[0].dia;
        const ultimo = rastreio.arquivos[rastreio.arquivos.length - 1].dia;
        const dias = [];
        for (let dia = primeiro; dia <= ultimo && dias.length < 1000; dia = this.somar_dias(dia, 1)) {
            dias.push(dia);
        }
        const maximo = Math.max(1, Math.max.apply(null, Array.from(por_dia.values()).map((dia) => dia.total)));

        const fragmento = document.createDocumentFragment();
        dias.forEach((dia) => {
            const valor = por_dia.get(dia);
            if (!valor || !valor.total) {
                const vazio = document.createElement('span');
                vazio.className = 'lv-intervalo' + (valor ? ' lv-dia-zero' : '');
                if (valor) {
                    vazio.title = this.formatar_texto(this.textos.rastreio_sem_ocorrencia, { dia: this.formatar_data(dia) });
                }
                fragmento.appendChild(vazio);
                return;
            }
            const barra = document.createElement('button');
            barra.type = 'button';
            barra.className = 'lv-intervalo lv-intervalo-barra';
            barra.dataset.acao = 'abrir_dia';
            barra.dataset.arquivo = valor.contagem.item.nome;
            barra.dataset.linha = String(valor.contagem.primeira_linha);
            barra.dataset.buscar = '1';
            const rotulo = this.formatar_texto(valor.total === 1 ? this.textos.rastreio_barra_um : this.textos.rastreio_barra, {
                dia: this.formatar_data(dia),
                total: this.formatar_numero(valor.total)
            });
            barra.setAttribute('aria-label', rotulo);
            barra.dataset.dica = rotulo;
            const pilha = document.createElement('span');
            pilha.className = 'lv-pilha';
            pilha.style.height = Math.max(4, Math.round(valor.total * 100 / maximo)) + '%';
            const segmento = document.createElement('span');
            segmento.className = 'lv-segmento lv-serie-dia';
            segmento.style.flexGrow = '1';
            pilha.appendChild(segmento);
            barra.appendChild(pilha);
            fragmento.appendChild(barra);
        });
        this.elemento('dias').replaceChildren(fragmento);

        // Ate 7 marcas no eixo, sempre com o primeiro e o ultimo dia
        const eixo = document.createDocumentFragment();
        const passo = Math.max(1, Math.ceil(dias.length / 7));
        dias.forEach((dia, indice) => {
            const ultimo_dia = indice === dias.length - 1;
            if (indice % passo !== 0 && !ultimo_dia) {
                return;
            }
            if (!ultimo_dia && dias.length - 1 - indice < passo) {
                return;
            }
            const marca = document.createElement('span');
            marca.className = 'lv-eixo-marca' + (ultimo_dia && dias.length > 1 ? ' lv-eixo-marca-fim' : '');
            if (ultimo_dia && dias.length > 1) {
                marca.style.right = '0';
            } else {
                marca.style.left = (indice / dias.length * 100) + '%';
            }
            marca.textContent = this.formatar_dia_curto(dia);
            eixo.appendChild(marca);
        });
        this.elemento('eixo-dias').replaceChildren(eixo);
        this.elemento('dias-area').hidden = false;
    },

    desenhar_tabela_dias: function (contagens) {
        const fragmento = document.createDocumentFragment();
        contagens.filter((contagem) => contagem.total > 0).reverse().forEach((contagem) => {
            const linha = document.createElement('tr');

            const dia = document.createElement('td');
            const abrir = document.createElement('button');
            abrir.type = 'button';
            abrir.className = 'btn btn-link btn-sm';
            abrir.dataset.acao = 'abrir_dia';
            abrir.dataset.arquivo = contagem.item.nome;
            abrir.dataset.linha = String(contagem.primeira_linha);
            abrir.dataset.buscar = '1';
            abrir.title = this.textos.abrir_dia;
            abrir.textContent = this.formatar_data(contagem.item.dia) + (contagem.item.atual ? ' (' + this.textos.hoje + ')' : '');
            dia.appendChild(abrir);

            const total = document.createElement('td');
            total.className = 'lv-coluna-numero';
            total.textContent = this.formatar_numero(contagem.total);

            linha.appendChild(dia);
            linha.appendChild(total);
            linha.appendChild(this.celula_hora(contagem.primeiro_minuto, contagem.primeira_linha, this.textos.ir_primeira, contagem.item.nome));
            linha.appendChild(this.celula_hora(contagem.ultimo_minuto, contagem.ultima_linha, this.textos.ir_ultima, contagem.item.nome));
            fragmento.appendChild(linha);
        });
        this.elemento('linhas-dias').replaceChildren(fragmento);
        this.elemento('tabela-dias').hidden = !this.elemento('linhas-dias').children.length;
    },

    // Abre o arquivo do dia (se for outro), vai para a linha e, se pedido, roda a busca do rastreio nele
    abrir_dia: async function (nome, linha, buscar) {
        if (!this.estado.arquivos.some((item) => item.nome === nome)) {
            return;
        }
        if (!this.estado.arquivo || this.estado.arquivo.nome !== nome) {
            this.elemento('arquivo').value = nome;
            await this.abrir_arquivo(nome);
            if (!this.estado.arquivo || this.estado.arquivo.nome !== nome) {
                return;
            }
        }
        if (linha >= this.estado.total_linhas) {
            // O arquivo cresceu depois da abertura: busca o total novo antes de ir para a linha
            const arquivo = this.estado.arquivo;
            try {
                const info = await this.chamar('info', { arquivo: nome });
                if (this.estado.arquivo !== arquivo) {
                    return;
                }
                this.crescer_total(info.total_linhas);
            } catch (erro) {
                this.tratar_erro(erro);
                return;
            }
        }
        if (linha >= 0) {
            this.selecionar(linha, true);
        }
        if (buscar && this.estado.rastreio) {
            this.preencher_busca(this.estado.rastreio.criterio);
            this.buscar();
        }
    },

    // ------------------------------------------------------------------
    // Acompanhar (follow) o log do dia
    // ------------------------------------------------------------------

    alternar_acompanhamento: function () {
        if (this.estado.acompanhando) {
            this.parar_acompanhamento();
        } else {
            this.iniciar_acompanhamento();
        }
    },

    iniciar_acompanhamento: function () {
        if (!this.estado.arquivo || !this.estado.arquivo.atual) {
            return;
        }
        this.estado.acompanhando = true;
        this.atualizar_botao_acompanhar();
        this.ir_para_fim();
        this.estado.temporizador = window.setInterval(() => this.verificar_crescimento(), this.INTERVALO_ACOMPANHAR_MS);
    },

    parar_acompanhamento: function () {
        this.estado.acompanhando = false;
        if (this.estado.temporizador) {
            window.clearInterval(this.estado.temporizador);
            this.estado.temporizador = null;
        }
        this.atualizar_botao_acompanhar();
    },

    atualizar_botao_acompanhar: function () {
        const botao = this.raiz.querySelector('[data-acao="acompanhar"]');
        const disponivel = !!(this.estado.arquivo && this.estado.arquivo.atual);
        botao.disabled = !disponivel;
        botao.setAttribute('aria-pressed', this.estado.acompanhando ? 'true' : 'false');
        botao.classList.toggle('active', this.estado.acompanhando);
    },

    verificar_crescimento: async function () {
        const arquivo = this.estado.arquivo;
        if (!arquivo || document.hidden) {
            return;
        }
        try {
            const info = await this.chamar('info', { arquivo: arquivo.nome });
            if (this.estado.arquivo !== arquivo || !this.estado.acompanhando) {
                return;
            }
            const geracao_anterior = this.estado.info && this.estado.info.geracao;
            if (geracao_anterior !== undefined && geracao_anterior !== null && info.geracao !== geracao_anterior) {
                // O arquivo virou (rotacao da meia-noite): reabre o novo e continua acompanhando
                const lista = await this.chamar('arquivos');
                if (this.estado.arquivo !== arquivo || !this.estado.acompanhando) {
                    return;
                }
                this.atualizar_lista_arquivos(lista.arquivos);
                if (!this.estado.arquivos.some((item) => item.nome === arquivo.nome)) {
                    this.parar_acompanhamento();
                    return;
                }
                await this.abrir_arquivo(arquivo.nome);
                if (this.estado.arquivo && this.estado.arquivo.atual) {
                    this.iniciar_acompanhamento();
                }
                return;
            }
            const anterior = this.estado.total_linhas;
            if (info.total_linhas !== anterior) {
                // A ultima pagina pode ter ganhado linhas: pede de novo
                this.estado.paginas.delete(Math.floor(Math.max(0, anterior - 1) / this.LINHAS_POR_PAGINA));
                if (info.total_linhas < anterior) {
                    this.estado.paginas.clear();
                }
                this.estado.total_linhas = info.total_linhas;
                this.estado.info = info;
                this.mostrar_info_arquivo();
                this.lista_principal.atualizar();
                this.ir_para_fim();
            } else {
                this.estado.info = info;
            }
        } catch (erro) {
            this.parar_acompanhamento();
            this.tratar_erro(erro);
        }
    },

    ir_para_fim: function () {
        this.estado.rolagem_programada = true;
        this.lista_principal.ir_para(Math.max(0, this.estado.total_linhas - 1), false);
        window.requestAnimationFrame(() => {
            this.estado.rolagem_programada = false;
        });
    },

    // ------------------------------------------------------------------
    // Download
    // ------------------------------------------------------------------

    // O link de download nao manda cabecalho: o servidor entrega um token de uso unico antes
    baixar: async function () {
        if (!this.estado.arquivo) {
            return;
        }
        const nome = this.estado.arquivo.nome;
        let preparo;
        try {
            preparo = await this.chamar('preparar_download', { arquivo: nome, zip: 1 });
        } catch (erro) {
            this.tratar_erro(erro);
            return;
        }
        const link = document.createElement('a');
        link.href = this.API + 'download?' + new URLSearchParams({ token: preparo.token }).toString();
        link.download = nome + '.zip';
        link.rel = 'noopener';
        document.body.appendChild(link);
        link.click();
        link.remove();
    },

    // ------------------------------------------------------------------
    // Eventos
    // ------------------------------------------------------------------

    ligar_eventos: function () {
        this.raiz.addEventListener('click', (evento) => this.tratar_clique(evento));

        this.elemento('arquivo').addEventListener('change', (evento) => this.abrir_arquivo(evento.target.value));

        const ao_entrar = (evento) => {
            const barra = evento.target.closest('.lv-intervalo-barra');
            if (barra) {
                this.mostrar_dica_barra(barra);
            }
        };
        [this.elemento('linha-tempo'), this.elemento('dias')].forEach((grafico) => {
            grafico.addEventListener('pointerover', ao_entrar);
            grafico.addEventListener('focusin', ao_entrar);
            grafico.addEventListener('pointerleave', () => this.esconder_dica_barra());
            grafico.addEventListener('focusout', () => this.esconder_dica_barra());
        });

        this.elemento('form-busca').addEventListener('submit', (evento) => {
            evento.preventDefault();
            this.buscar();
        });
        this.elemento('form-destaque').addEventListener('submit', (evento) => {
            evento.preventDefault();
            this.adicionar_destaque();
        });
        this.elemento('ir-linha').addEventListener('keydown', (evento) => {
            if (evento.key === 'Enter') {
                evento.preventDefault();
                this.ir_para_linha_digitada();
            }
        });

        const principal = this.elemento('rolagem-principal');
        principal.addEventListener('keydown', (evento) => this.tratar_teclado(evento));
        principal.addEventListener('scroll', () => {
            if (this.estado.acompanhando && !this.estado.rolagem_programada && !this.lista_principal.no_fim()) {
                this.parar_acompanhamento();
            }
        }, { passive: true });

        this.elemento('rolagem-resultados').addEventListener('keydown', (evento) => {
            if (evento.key === 'n' || evento.key === 'N') {
                evento.preventDefault();
                this.navegar_resultado(evento.shiftKey ? -1 : 1);
            }
        });

        this.ligar_divisor();

        if (window.ResizeObserver) {
            const observador = new ResizeObserver(() => {
                this.lista_principal.atualizar();
                this.lista_resultados.atualizar();
            });
            observador.observe(principal);
            observador.observe(this.elemento('rolagem-resultados'));
        }
        this.atualizar_lista_destaques();
    },

    tratar_clique: function (evento) {
        const alvo = evento.target;
        const botao = alvo.closest('[data-acao]');
        if (botao && this.raiz.contains(botao)) {
            this.executar_acao(botao.dataset.acao, botao);
            return;
        }
        const linha = alvo.closest('.lv-linha');
        if (!linha || linha.dataset.linha === undefined) {
            return;
        }
        const numero = parseInt(linha.dataset.linha, 10);
        if (linha.classList.contains('lv-resultado')) {
            this.selecionar(numero, true);
            this.elemento('rolagem-principal').focus({ preventScroll: true });
            return;
        }
        if (alvo.closest('.lv-numero')) {
            this.alternar_marcador(numero);
        }
        this.selecionar(numero, false);
        this.elemento('rolagem-principal').focus({ preventScroll: true });
    },

    executar_acao: function (acao, botao) {
        const acoes = {
            atualizar_lista: () => this.recarregar_lista(),
            acompanhar: () => this.alternar_acompanhamento(),
            painel_marcadores: () => this.alternar_painel('marcadores', botao),
            painel_destaques: () => this.alternar_painel('destaques', botao),
            painel_resumo: () => this.alternar_painel('resumo', botao),
            atualizar_resumo: () => this.carregar_resumo(),
            buscar_grupo: () => this.buscar_grupo(parseInt(botao.dataset.indice, 10)),
            painel_rastreio: () => this.alternar_painel('rastreio', botao),
            rastrear: () => this.rastrear(),
            parar_rastreio: () => this.cancelar_rastreio(),
            rastrear_grupo: () => this.rastrear_grupo(parseInt(botao.dataset.indice, 10)),
            abrir_dia: () => this.abrir_dia(botao.dataset.arquivo, parseInt(botao.dataset.linha, 10), botao.dataset.buscar === '1'),
            ir_linha: () => this.selecionar(parseInt(botao.dataset.linha, 10), true),
            baixar: () => this.baixar(),
            parar_busca: () => this.cancelar_busca(),
            ir_marcador: () => this.selecionar(parseInt(botao.dataset.linha, 10), true),
            remover_marcador: () => this.alternar_marcador(parseInt(botao.dataset.linha, 10)),
            remover_destaque: () => this.remover_destaque(parseInt(botao.dataset.indice, 10))
        };
        if (acoes[acao]) {
            acoes[acao]();
        }
    },

    alternar_painel: function (nome, botao) {
        const painel = this.raiz.querySelector('[data-painel="' + nome + '"]');
        const abrir = painel.hidden;
        this.raiz.querySelectorAll('[data-painel]').forEach((outro) => {
            outro.hidden = true;
        });
        this.raiz.querySelectorAll('[data-acao^="painel_"]').forEach((outro) => {
            outro.setAttribute('aria-expanded', 'false');
        });
        painel.hidden = !abrir;
        botao.setAttribute('aria-expanded', abrir ? 'true' : 'false');
        if (abrir && nome === 'marcadores') {
            this.atualizar_marcadores();
        }
        if (abrir && nome === 'resumo' && !this.estado.resumo) {
            this.carregar_resumo();
        }
        if (abrir && nome === 'rastreio' && !this.estado.rastreio
            && this.raiz.querySelector('[data-acao="parar_rastreio"]').disabled) {
            const criterio = this.criterio_da_busca();
            this.mostrar_criterio_rastreio(criterio);
            this.elemento('rastreio-status').textContent = !criterio.termo && !criterio.niveis.length
                ? this.textos.rastreio_sem_criterio
                : '';
        }
    },

    abrir_painel: function (nome) {
        if (this.raiz.querySelector('[data-painel="' + nome + '"]').hidden) {
            this.alternar_painel(nome, this.raiz.querySelector('[data-acao="painel_' + nome + '"]'));
        }
    },

    ligar_divisor: function () {
        const divisor = this.elemento('divisor');
        const area = this.elemento('area-principal');
        let inicio_y = 0;
        let altura_inicial = 0;
        const mover = (evento) => {
            this.definir_altura(altura_inicial + (evento.clientY - inicio_y));
        };
        // A captura manda os eventos ao divisor mesmo com o ponteiro fora da janela
        let arrastando = false;
        const soltar = () => {
            if (!arrastando) {
                return;
            }
            arrastando = false;
            this.gravar_armazenado('altura', area.offsetHeight);
        };
        divisor.addEventListener('pointerdown', (evento) => {
            evento.preventDefault();
            inicio_y = evento.clientY;
            altura_inicial = area.offsetHeight;
            arrastando = true;
            if (divisor.setPointerCapture) {
                divisor.setPointerCapture(evento.pointerId);
            }
        });
        divisor.addEventListener('pointermove', (evento) => {
            if (arrastando) {
                mover(evento);
            }
        });
        divisor.addEventListener('pointerup', soltar);
        divisor.addEventListener('pointercancel', soltar);
        divisor.addEventListener('lostpointercapture', soltar);
        divisor.addEventListener('keydown', (evento) => {
            if (evento.key === 'ArrowUp' || evento.key === 'ArrowDown') {
                evento.preventDefault();
                this.definir_altura(area.offsetHeight + (evento.key === 'ArrowDown' ? 24 : -24));
                this.gravar_armazenado('altura', area.offsetHeight);
            }
        });
    },

    definir_altura: function (altura) {
        const maxima = Math.max(200, Math.round(window.innerHeight * 0.85));
        const valor = Math.max(120, Math.min(maxima, Math.round(altura)));
        this.elemento('area-principal').style.height = valor + 'px';
    },

    aplicar_altura_salva: function () {
        const altura = Number(this.ler_armazenado('altura', 0));
        if (altura > 0) {
            this.definir_altura(altura);
        }
    },

    // ------------------------------------------------------------------
    // Apoio
    // ------------------------------------------------------------------

    elemento: function (marcador) {
        return this.raiz.querySelector('[data-' + marcador + ']');
    },

    ler_textos: function () {
        const bloco = document.getElementById('logViewerTextos_' + this.instanceId);
        try {
            return bloco ? JSON.parse(bloco.textContent) : {};
        } catch (erro) {
            return {};
        }
    },

    ler_armazenado: function (chave, padrao) {
        try {
            const texto = window.localStorage.getItem(this.CHAVE_ARMAZENAMENTO + chave);
            if (texto === null) {
                return padrao;
            }
            const valor = JSON.parse(texto);
            // Valor de outra versao (ou mexido a mao) com tipo diferente do esperado: usa o padrao
            if (padrao !== null && (Array.isArray(padrao) !== Array.isArray(valor) || typeof padrao !== typeof valor)) {
                return padrao;
            }
            return valor;
        } catch (erro) {
            return padrao;
        }
    },

    gravar_armazenado: function (chave, valor) {
        try {
            window.localStorage.setItem(this.CHAVE_ARMAZENAMENTO + chave, JSON.stringify(valor));
        } catch (erro) {
            // Navegador sem armazenamento local: segue sem guardar
        }
    },

    escapar_regex: function (texto) {
        return String(texto).replace(/[.*+?^()|\\{}\]\[]/g, '\\' + '$&').replace(/\$/g, '\\x24');
    },

    formatar_numero: function (valor) {
        return Number(valor || 0).toLocaleString();
    },

    formatar_tamanho: function (bytes) {
        const unidades = ['B', 'KB', 'MB', 'GB'];
        let tamanho = Number(bytes) || 0;
        let indice = 0;
        while (tamanho >= 1024 && indice < unidades.length - 1) {
            tamanho = tamanho / 1024;
            indice++;
        }
        return tamanho.toLocaleString(undefined, { maximumFractionDigits: 1 }) + ' ' + unidades[indice];
    },

    // Troca {chave} no texto traduzido pelos valores
    formatar_texto: function (modelo, valores) {
        return String(modelo || '').replace(/\{(\w+)\}/g, (inteiro, chave) => (chave in valores ? String(valores[chave]) : inteiro));
    },

    formatar_dia_curto: function (texto) {
        const partes = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(texto || ''));
        if (!partes) {
            return String(texto || '');
        }
        const data = new Date(Number(partes[1]), Number(partes[2]) - 1, Number(partes[3]));
        return data.toLocaleDateString(undefined, { day: '2-digit', month: '2-digit' });
    },

    formatar_data: function (texto) {
        const partes = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(texto || ''));
        if (!partes) {
            return String(texto || '');
        }
        const data = new Date(Number(partes[1]), Number(partes[2]) - 1, Number(partes[3]));
        return data.toLocaleDateString(undefined, { weekday: 'short', day: '2-digit', month: '2-digit', year: 'numeric' });
    }
});
