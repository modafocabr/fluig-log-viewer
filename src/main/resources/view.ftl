<div id="wcmLogViewer_${instanceId}" class="fluig-style-guide super-widget wcm-widget-class wcm-log-viewer" data-params="LogViewer.instance()">

    <script type="application/json" id="logViewerTextos_${instanceId}">{
        "carregando": "${i18n.getTranslation('lv.carregando')?json_string}",
        "nao_autenticado": "${i18n.getTranslation('lv.nao_autenticado')?json_string}",
        "sem_permissao": "${i18n.getTranslation('lv.sem_permissao')?json_string}",
        "erro_servidor": "${i18n.getTranslation('lv.erro_servidor')?json_string}",
        "regex_invalida": "${i18n.getTranslation('lv.regex_invalida')?json_string}",
        "grupo_servidor": "${i18n.getTranslation('lv.grupo_servidor')?json_string}",
        "grupo_outros": "${i18n.getTranslation('lv.grupo_outros')?json_string}",
        "grupo_desempenho": "${i18n.getTranslation('lv.grupo_desempenho')?json_string}",
        "hoje": "${i18n.getTranslation('lv.hoje')?json_string}",
        "linhas": "${i18n.getTranslation('lv.linhas')?json_string}",
        "resultados": "${i18n.getTranslation('lv.resultados')?json_string}",
        "buscando": "${i18n.getTranslation('lv.buscando')?json_string}",
        "busca_fim": "${i18n.getTranslation('lv.busca_fim')?json_string}",
        "busca_parada": "${i18n.getTranslation('lv.busca_parada')?json_string}",
        "busca_limite": "${i18n.getTranslation('lv.busca_limite')?json_string}",
        "sem_marcadores": "${i18n.getTranslation('lv.sem_marcadores')?json_string}",
        "sem_destaques": "${i18n.getTranslation('lv.sem_destaques')?json_string}",
        "remover": "${i18n.getTranslation('lv.remover')?json_string}",
        "linha": "${i18n.getTranslation('lv.linha')?json_string}",
        "acompanhando": "${i18n.getTranslation('lv.acompanhando')?json_string}",
        "linha_inexistente": "${i18n.getTranslation('lv.linha_inexistente')?json_string}",
        "cor": "${i18n.getTranslation('lv.cor')?json_string}",
        "destaque_lento": "${i18n.getTranslation('lv.destaque_lento')?json_string}",
        "destaques_desligados": "${i18n.getTranslation('lv.destaques_desligados')?json_string}",
        "analisando": "${i18n.getTranslation('lv.analisando')?json_string}",
        "grupos_rotulo": "${i18n.getTranslation('lv.grupos_rotulo')?json_string}",
        "fora_dos_grupos": "${i18n.getTranslation('lv.fora_dos_grupos')?json_string}",
        "sem_ocorrencias": "${i18n.getTranslation('lv.sem_ocorrencias')?json_string}",
        "buscar_ocorrencias": "${i18n.getTranslation('lv.buscar_ocorrencias')?json_string}",
        "ir_primeira": "${i18n.getTranslation('lv.ir_primeira')?json_string}",
        "ir_ultima": "${i18n.getTranslation('lv.ir_ultima')?json_string}",
        "rastreio_resumo": "${i18n.getTranslation('lv.rastreio_resumo')?json_string}",
        "rastreio_primeira": "${i18n.getTranslation('lv.rastreio_primeira')?json_string}",
        "rastreio_ultima": "${i18n.getTranslation('lv.rastreio_ultima')?json_string}",
        "rastreio_progresso": "${i18n.getTranslation('lv.rastreio_progresso')?json_string}",
        "rastreio_parado": "${i18n.getTranslation('lv.rastreio_parado')?json_string}",
        "rastreio_sem_criterio": "${i18n.getTranslation('lv.rastreio_sem_criterio')?json_string}",
        "rastreio_sem_arquivos": "${i18n.getTranslation('lv.rastreio_sem_arquivos')?json_string}",
        "rastreio_nenhuma": "${i18n.getTranslation('lv.rastreio_nenhuma')?json_string}",
        "rastreio_ignoradas": "${i18n.getTranslation('lv.rastreio_ignoradas')?json_string}",
        "rastreio_barra": "${i18n.getTranslation('lv.rastreio_barra')?json_string}",
        "rastreio_sem_ocorrencia": "${i18n.getTranslation('lv.rastreio_sem_ocorrencia')?json_string}",
        "abrir_dia": "${i18n.getTranslation('lv.abrir_dia')?json_string}",
        "rastrear_grupo": "${i18n.getTranslation('lv.rastrear_grupo')?json_string}",
        "criterio": "${i18n.getTranslation('lv.criterio')?json_string}",
        "todos_niveis": "${i18n.getTranslation('lv.todos_niveis')?json_string}",
        "resultado": "${i18n.getTranslation('lv.resultado')?json_string}",
        "linha_um": "${i18n.getTranslation('lv.linha_um')?json_string}",
        "busca_sem_criterio": "${i18n.getTranslation('lv.busca_sem_criterio')?json_string}",
        "arquivo_indisponivel": "${i18n.getTranslation('lv.arquivo_indisponivel')?json_string}",
        "pedido_invalido": "${i18n.getTranslation('lv.pedido_invalido')?json_string}",
        "erro_interno": "${i18n.getTranslation('lv.erro_interno')?json_string}",
        "maiusculas": "${i18n.getTranslation('lv.maiusculas')?json_string}",
        "rastreio_resumo_um": "${i18n.getTranslation('lv.rastreio_resumo_um')?json_string}",
        "rastreio_barra_um": "${i18n.getTranslation('lv.rastreio_barra_um')?json_string}"
    }</script>

    <div class="alert alert-danger" role="alert" data-aviso hidden></div>

    <p class="lv-inicio" role="status" data-carregando>${i18n.getTranslation('lv.carregando')?html}</p>

    <div class="lv-conteudo" data-conteudo hidden>

        <div class="lv-barra" role="toolbar" aria-label="${i18n.getTranslation('lv.barra')?html}">
            <label class="sr-only" for="lvArquivo_${instanceId}">${i18n.getTranslation('lv.arquivo')?html}</label>
            <select id="lvArquivo_${instanceId}" name="lvArquivo_${instanceId}" class="form-control input-sm lv-arquivo" data-arquivo></select>
            <button type="button" class="btn btn-default btn-sm" data-acao="atualizar_lista" title="${i18n.getTranslation('lv.atualizar_lista')?html}">
                <i class="flaticon flaticon-refresh icon-sm" aria-hidden="true"></i>
                <span class="sr-only">${i18n.getTranslation('lv.atualizar_lista')?html}</span>
            </button>
            <span class="lv-info" data-info aria-live="polite"></span>

            <span class="lv-separador" aria-hidden="true"></span>

            <label class="sr-only" for="lvIrLinha_${instanceId}">${i18n.getTranslation('lv.ir_para_linha')?html}</label>
            <input id="lvIrLinha_${instanceId}" name="lvIrLinha_${instanceId}" type="number" min="1" class="form-control input-sm lv-ir-linha" placeholder="${i18n.getTranslation('lv.ir_para_linha')?html}" data-ir-linha>

            <button type="button" class="btn btn-default btn-sm" data-acao="acompanhar" aria-pressed="false" title="${i18n.getTranslation('lv.acompanhar_dica')?html}">
                <i class="flaticon flaticon-play icon-sm" aria-hidden="true"></i>
                ${i18n.getTranslation('lv.acompanhar')?html}
            </button>
            <button type="button" class="btn btn-default btn-sm" data-acao="painel_marcadores" aria-expanded="false" title="${i18n.getTranslation('lv.marcadores_dica')?html}">
                <i class="flaticon flaticon-bookmark icon-sm" aria-hidden="true"></i>
                ${i18n.getTranslation('lv.marcadores')?html}
                <span class="badge" data-contador-marcadores>0</span>
            </button>
            <button type="button" class="btn btn-default btn-sm" data-acao="painel_destaques" aria-expanded="false">
                ${i18n.getTranslation('lv.destaques')?html}
            </button>
            <button type="button" class="btn btn-default btn-sm" data-acao="painel_resumo" aria-expanded="false" title="${i18n.getTranslation('lv.resumo_dica')?html}">
                <i class="flaticon flaticon-bar-chart-time icon-sm" aria-hidden="true"></i>
                ${i18n.getTranslation('lv.resumo')?html}
            </button>
            <button type="button" class="btn btn-default btn-sm" data-acao="painel_rastreio" aria-expanded="false" title="${i18n.getTranslation('lv.dias_dica')?html}">
                <i class="flaticon flaticon-calendar icon-sm" aria-hidden="true"></i>
                ${i18n.getTranslation('lv.dias')?html}
            </button>
            <button type="button" class="btn btn-default btn-sm" data-acao="baixar" title="${i18n.getTranslation('lv.baixar_dica')?html}">
                <i class="flaticon flaticon-download icon-sm" aria-hidden="true"></i>
                ${i18n.getTranslation('lv.baixar')?html}
            </button>
        </div>

        <div class="lv-painel" data-painel="marcadores" hidden>
            <div class="lv-painel-titulo">${i18n.getTranslation('lv.marcadores')?html}</div>
            <ul class="lv-lista-painel" data-lista-marcadores></ul>
            <p class="lv-dica">${i18n.getTranslation('lv.marcadores_ajuda')?html}</p>
        </div>

        <div class="lv-painel" data-painel="destaques" hidden>
            <div class="lv-painel-titulo">${i18n.getTranslation('lv.destaques')?html}</div>
            <ul class="lv-lista-painel" data-lista-destaques></ul>
            <form class="lv-form-destaque" data-form-destaque>
                <label class="sr-only" for="lvDestaqueTexto_${instanceId}">${i18n.getTranslation('lv.destaque_texto')?html}</label>
                <input id="lvDestaqueTexto_${instanceId}" name="lvDestaqueTexto_${instanceId}" type="text" class="form-control input-sm" maxlength="200" placeholder="${i18n.getTranslation('lv.destaque_texto')?html}" data-destaque-texto required>
                <label class="checkbox-inline">
                    <input id="lvDestaqueRegex_${instanceId}" name="lvDestaqueRegex_${instanceId}" type="checkbox" data-destaque-regex> ${i18n.getTranslation('lv.regex')?html}
                </label>
                <label class="sr-only" for="lvDestaqueCor_${instanceId}">${i18n.getTranslation('lv.cor')?html}</label>
                <select id="lvDestaqueCor_${instanceId}" name="lvDestaqueCor_${instanceId}" class="form-control input-sm lv-cor" data-destaque-cor>
                    <option value="1">${i18n.getTranslation('lv.cor_azul')?html}</option>
                    <option value="2">${i18n.getTranslation('lv.cor_verde')?html}</option>
                    <option value="3">${i18n.getTranslation('lv.cor_amarela')?html}</option>
                    <option value="4">${i18n.getTranslation('lv.cor_vermelha')?html}</option>
                    <option value="5">${i18n.getTranslation('lv.cor_marca')?html}</option>
                    <option value="6">${i18n.getTranslation('lv.cor_cinza')?html}</option>
                </select>
                <button type="submit" class="btn btn-primary btn-sm">${i18n.getTranslation('lv.adicionar')?html}</button>
            </form>
        </div>

        <div class="lv-painel lv-painel-resumo" data-painel="resumo" hidden>
            <div class="lv-painel-cabecalho">
                <span class="lv-painel-titulo">${i18n.getTranslation('lv.resumo')?html}</span>
                <span class="lv-dica" data-resumo-status aria-live="polite"></span>
                <button type="button" class="btn btn-link btn-sm" data-acao="atualizar_resumo">
                    <i class="flaticon flaticon-refresh icon-sm" aria-hidden="true"></i>
                    ${i18n.getTranslation('lv.atualizar_resumo')?html}
                </button>
            </div>

            <figure class="lv-linha-tempo-area" data-linha-tempo-area hidden>
                <figcaption class="lv-legenda">
                    <span class="lv-legenda-titulo">${i18n.getTranslation('lv.linha_tempo')?html}</span>
                    <span class="lv-legenda-item"><span class="lv-amostra-serie lv-serie-erro" aria-hidden="true"></span>ERROR</span>
                    <span class="lv-legenda-item"><span class="lv-amostra-serie lv-serie-aviso" aria-hidden="true"></span>WARN</span>
                </figcaption>
                <div class="lv-linha-tempo" data-linha-tempo role="group" aria-label="${i18n.getTranslation('lv.linha_tempo')?html}"></div>
                <div class="lv-eixo" data-eixo aria-hidden="true"></div>
                <div class="lv-dica-barra" role="tooltip" hidden></div>
            </figure>

            <div class="lv-tabela-grupos" data-tabela-grupos hidden>
                <table class="table table-condensed table-hover">
                    <caption class="sr-only">${i18n.getTranslation('lv.grupos')?html}</caption>
                    <thead>
                        <tr>
                            <th scope="col">${i18n.getTranslation('lv.nivel')?html}</th>
                            <th scope="col" class="lv-coluna-numero">${i18n.getTranslation('lv.ocorrencias')?html}</th>
                            <th scope="col">${i18n.getTranslation('lv.mensagem')?html}</th>
                            <th scope="col">${i18n.getTranslation('lv.primeira')?html}</th>
                            <th scope="col">${i18n.getTranslation('lv.ultima')?html}</th>
                            <th scope="col"><span class="sr-only">${i18n.getTranslation('lv.acoes')?html}</span></th>
                        </tr>
                    </thead>
                    <tbody data-grupos></tbody>
                </table>
            </div>
            <p class="lv-dica">${i18n.getTranslation('lv.resumo_ajuda')?html}</p>
        </div>

        <div class="lv-painel lv-painel-resumo" data-painel="rastreio" hidden>
            <div class="lv-painel-cabecalho">
                <span class="lv-painel-titulo">${i18n.getTranslation('lv.rastreio')?html}</span>
                <label for="lvPeriodo_${instanceId}" class="lv-rotulo-hora">${i18n.getTranslation('lv.periodo')?html}</label>
                <select id="lvPeriodo_${instanceId}" name="lvPeriodo_${instanceId}" class="form-control input-sm lv-periodo" data-periodo>
                    <option value="7">${i18n.getTranslation('lv.periodo_7')?html}</option>
                    <option value="30" selected>${i18n.getTranslation('lv.periodo_30')?html}</option>
                    <option value="90">${i18n.getTranslation('lv.periodo_90')?html}</option>
                    <option value="0">${i18n.getTranslation('lv.periodo_todos')?html}</option>
                </select>
                <button type="button" class="btn btn-primary btn-sm" data-acao="rastrear">
                    <i class="flaticon flaticon-calendar icon-sm" aria-hidden="true"></i>
                    ${i18n.getTranslation('lv.rastrear')?html}
                </button>
                <button type="button" class="btn btn-default btn-sm" data-acao="parar_rastreio" disabled>${i18n.getTranslation('lv.parar')?html}</button>
            </div>
            <p class="lv-dica lv-rastreio-criterio" data-rastreio-criterio></p>
            <p class="lv-dica" data-rastreio-status aria-live="polite"></p>

            <figure class="lv-linha-tempo-area" data-dias-area hidden>
                <figcaption class="lv-legenda">
                    <span class="lv-legenda-item"><span class="lv-amostra-serie lv-serie-dia" aria-hidden="true"></span>${i18n.getTranslation('lv.ocorrencias_por_dia')?html}</span>
                </figcaption>
                <div class="lv-linha-tempo" data-dias role="group" aria-label="${i18n.getTranslation('lv.ocorrencias_por_dia')?html}"></div>
                <div class="lv-eixo" data-eixo-dias aria-hidden="true"></div>
                <div class="lv-dica-barra" role="tooltip" hidden></div>
            </figure>

            <div class="lv-tabela-grupos" data-tabela-dias hidden>
                <table class="table table-condensed table-hover">
                    <caption class="sr-only">${i18n.getTranslation('lv.ocorrencias_por_dia')?html}</caption>
                    <thead>
                        <tr>
                            <th scope="col">${i18n.getTranslation('lv.dia')?html}</th>
                            <th scope="col" class="lv-coluna-numero">${i18n.getTranslation('lv.ocorrencias')?html}</th>
                            <th scope="col">${i18n.getTranslation('lv.primeira')?html}</th>
                            <th scope="col">${i18n.getTranslation('lv.ultima')?html}</th>
                        </tr>
                    </thead>
                    <tbody data-linhas-dias></tbody>
                </table>
            </div>
            <p class="lv-dica">${i18n.getTranslation('lv.rastreio_ajuda')?html}</p>
        </div>

        <div class="lv-area" data-area-principal>
            <div class="lv-rolagem" data-rolagem-principal tabindex="0" role="region" aria-label="${i18n.getTranslation('lv.area_log')?html}">
                <div class="lv-espaco" data-espaco></div>
                <div class="lv-janela" data-janela></div>
            </div>
        </div>

        <div class="lv-divisor" data-divisor role="separator" aria-orientation="horizontal" tabindex="0" title="${i18n.getTranslation('lv.divisor')?html}"></div>

        <div class="lv-busca">
            <form class="lv-form-busca" data-form-busca role="search">
                <label class="sr-only" for="lvTermo_${instanceId}">${i18n.getTranslation('lv.termo')?html}</label>
                <input id="lvTermo_${instanceId}" name="lvTermo_${instanceId}" type="text" class="form-control input-sm lv-termo" maxlength="500" placeholder="${i18n.getTranslation('lv.termo')?html}" data-termo>
                <label class="checkbox-inline">
                    <input id="lvRegex_${instanceId}" name="lvRegex_${instanceId}" type="checkbox" data-regex> ${i18n.getTranslation('lv.regex')?html}
                </label>
                <label class="checkbox-inline">
                    <input id="lvMaiusculas_${instanceId}" name="lvMaiusculas_${instanceId}" type="checkbox" data-maiusculas> ${i18n.getTranslation('lv.maiusculas')?html}
                </label>
                <span class="lv-separador" aria-hidden="true"></span>
                <label class="checkbox-inline lv-nivel-opcao lv-nivel-ERROR">
                    <input id="lvNivelErro_${instanceId}" name="lvNivelErro_${instanceId}" type="checkbox" value="ERROR" data-nivel> ERROR
                </label>
                <label class="checkbox-inline lv-nivel-opcao lv-nivel-WARN">
                    <input id="lvNivelAviso_${instanceId}" name="lvNivelAviso_${instanceId}" type="checkbox" value="WARN" data-nivel> WARN
                </label>
                <label class="checkbox-inline lv-nivel-opcao">
                    <input id="lvNivelInfo_${instanceId}" name="lvNivelInfo_${instanceId}" type="checkbox" value="INFO" data-nivel> INFO
                </label>
                <label class="checkbox-inline lv-nivel-opcao lv-nivel-DEBUG">
                    <input id="lvNivelDebug_${instanceId}" name="lvNivelDebug_${instanceId}" type="checkbox" value="DEBUG" data-nivel> DEBUG
                </label>
                <span class="lv-separador" aria-hidden="true"></span>
                <label for="lvDe_${instanceId}" class="lv-rotulo-hora">${i18n.getTranslation('lv.de')?html}</label>
                <input id="lvDe_${instanceId}" name="lvDe_${instanceId}" type="time" class="form-control input-sm lv-hora" data-de>
                <label for="lvAte_${instanceId}" class="lv-rotulo-hora">${i18n.getTranslation('lv.ate')?html}</label>
                <input id="lvAte_${instanceId}" name="lvAte_${instanceId}" type="time" class="form-control input-sm lv-hora" data-ate>
                <button type="submit" class="btn btn-primary btn-sm" data-botao-buscar>
                    <i class="flaticon flaticon-search icon-sm" aria-hidden="true"></i>
                    ${i18n.getTranslation('lv.buscar')?html}
                </button>
                <button type="button" class="btn btn-default btn-sm" data-acao="parar_busca" disabled>${i18n.getTranslation('lv.parar')?html}</button>
                <button type="button" class="btn btn-default btn-sm" data-acao="rastrear" title="${i18n.getTranslation('lv.rastrear_dica')?html}">
                    <i class="flaticon flaticon-calendar icon-sm" aria-hidden="true"></i>
                    ${i18n.getTranslation('lv.rastrear')?html}
                </button>
                <span class="lv-status-busca" data-status-busca aria-live="polite"></span>
            </form>
            <div class="lv-rolagem lv-rolagem-resultados" data-rolagem-resultados tabindex="0" role="region" aria-label="${i18n.getTranslation('lv.area_resultados')?html}">
                <div class="lv-espaco" data-espaco></div>
                <div class="lv-janela" data-janela></div>
            </div>
        </div>

        <p class="lv-dica lv-atalhos">${i18n.getTranslation('lv.atalhos')?html}</p>
    </div>
</div>
