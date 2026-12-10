// Converte os .properties de i18n para ASCII (\uXXXX) e gera o arquivo base a partir do pt_BR.
// O Fluig le .properties como ISO-8859-1: acento direto sai quebrado na tela.
// Uso: node apoio/escapar_properties.js
'use strict';

const fs = require('fs');
const path = require('path');

const PASTA = path.join(__dirname, '..', 'src', 'main', 'resources');
const CODIGO = 'wcm_log_viewer';
const IDIOMAS = ['pt_BR', 'en_US', 'es'];

function escapar(texto) {
    let saida = '';
    for (const caractere of texto) {
        const codigo = caractere.codePointAt(0);
        if (codigo > 0xffff) {
            throw new Error('Caractere de 4 bytes nao e permitido: ' + caractere);
        }
        saida += codigo > 0x7e ? '\\u' + codigo.toString(16).padStart(4, '0') : caractere;
    }
    return saida;
}

for (const idioma of IDIOMAS) {
    const arquivo = path.join(PASTA, CODIGO + '_' + idioma + '.properties');
    const original = fs.readFileSync(arquivo, 'utf8').replace(/^﻿/, '');
    const convertido = escapar(original);
    fs.writeFileSync(arquivo, convertido, 'ascii');
    if (idioma === 'pt_BR') {
        fs.writeFileSync(path.join(PASTA, CODIGO + '.properties'), convertido, 'ascii');
    }
    console.log('ok ' + path.basename(arquivo));
}
