# Fork pt-BR do Eta

Este fork adiciona interface em portugues brasileiro, bolha flutuante, marcar area, OCR offline, traducao de tela, gestos, tile/widget e economia de bateria, com opcoes nas configuracoes do assistente flutuante.

A compilacao oficial e somente a versao release, pelo workflow **Eta Build** no GitHub Actions (push na `main` ou execucao manual). O artefato APK release fica disponivel na pagina da execucao por 14 dias.

Sem os secrets fixos `ETA_RELEASE_*`, cada build usa uma chave de assinatura efemera e nao instala por cima de versoes anteriores. Veja `.github/RELEASING.md`.
