<div id="logViewer_${instanceId}" class="fluig-style-guide super-widget wcm-widget-class log-viewer" data-params="LogViewer.instance()">

    <script type="application/json" id="logViewerTextos_${instanceId}">{
        "executando": "${i18n.getTranslation('sonda.executando')?json_string}",
        "copiado": "${i18n.getTranslation('sonda.copiado')?json_string}",
        "erro_backend": "${i18n.getTranslation('sonda.erro_backend')?json_string}",
        "nao_autenticado": "${i18n.getTranslation('sonda.nao_autenticado')?json_string}",
        "sem_permissao": "${i18n.getTranslation('sonda.sem_permissao')?json_string}",
        "ok": "${i18n.getTranslation('sonda.ok')?json_string}",
        "sem_arquivos": "${i18n.getTranslation('sonda.sem_arquivos')?json_string}"
    }</script>

    <div class="panel panel-default">
        <div class="panel-heading">
            <h3 class="panel-title">${i18n.getTranslation('sonda.titulo')}</h3>
        </div>
        <div class="panel-body">
            <p>${i18n.getTranslation('sonda.descricao')}</p>
            <p>
                <button type="button" class="btn btn-primary" data-executar>${i18n.getTranslation('sonda.executar')}</button>
                <button type="button" class="btn btn-default" data-copiar disabled>${i18n.getTranslation('sonda.copiar')}</button>
            </p>
            <div class="alert" role="status" data-resumo hidden></div>
        </div>
    </div>

    <div class="panel panel-default" data-secao-arquivos hidden>
        <div class="panel-heading">
            <h3 class="panel-title">${i18n.getTranslation('sonda.secao_arquivos')}</h3>
        </div>
        <div class="panel-body">
            <table class="table table-condensed table-striped">
                <thead>
                    <tr>
                        <th>${i18n.getTranslation('sonda.coluna_nome')}</th>
                        <th>${i18n.getTranslation('sonda.coluna_tamanho')}</th>
                        <th>${i18n.getTranslation('sonda.coluna_data')}</th>
                    </tr>
                </thead>
                <tbody data-arquivos></tbody>
            </table>
        </div>
    </div>

    <div class="panel panel-default" data-secao-linhas hidden>
        <div class="panel-heading">
            <h3 class="panel-title">${i18n.getTranslation('sonda.secao_linhas')}</h3>
        </div>
        <div class="panel-body">
            <pre class="log-viewer-saida" data-linhas></pre>
        </div>
    </div>

    <div class="panel panel-default" data-secao-json hidden>
        <div class="panel-heading">
            <h3 class="panel-title">${i18n.getTranslation('sonda.secao_json')}</h3>
        </div>
        <div class="panel-body">
            <pre class="log-viewer-saida" data-json></pre>
        </div>
    </div>
</div>
