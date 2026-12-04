# Estado da versão 0.1.0

## Implementado

- Android nativo Kotlin/Compose, com modo escuro padrão e opção claro/sistema.
- Casa e Carro separados; categorias de Contas da casa e Alimentação; cadastro, edição e arquivamento de categorias, veículos e pagamentos.
- Histórico com edição/exclusão, horário, estabelecimento, indicador de pagamento e configurações de visibilidade e ordenação.
- Despesas com centavos inteiros, data/hora editável, observações, endereço manual e coordenadas opcionais coletadas por ação explícita.
- Abastecimento com litros, hodômetro opcional, combustível, tanque completo e preço por litro.
- Relatórios por categoria, estabelecimento, mês e pagamento, comparando valor e quantidade de compras; filtros de período, espaço, categoria, pagamento, estabelecimento e veículo; configurações de relatório salvas.
- JSON versionado com cadastros, despesas e preferências, validação de integridade, confirmação antes de substituir e restauração transacional com cópia local de recuperação.
- Room com schema exportado e armazenamento privado; sem permissão de internet, analytics ou backup automático do Android.

## Verificação

Executados com JDK 17, Gradle 8.11.1 e Android SDK 35:

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --no-daemon
```

31 testes passaram: 22 de domínio/backup/relatórios, 5 de persistência SQLite e recuperação, 3 de interface e 1 da MainActivity real, incluindo inicialização e salvamento de compra offline. A análise Android não apontou erros; há avisos de versões mais recentes de dependências. As versões atuais foram mantidas por compatibilidade com o toolchain disponível.

O APK release foi compilado com assinatura própria e verificado com apksigner (assinatura v2, certificado CN=Keevo). O manifesto compilado confirma Android 8+, identificador app.keevo e somente permissões de localização, além da permissão interna de receptor do AndroidX; não há internet. O artefato não contém bibliotecas de teste, referências a caminhos locais ou arquivos de assinatura nos termos examinados. Os testes não usam dados pessoais. A validação Android usa Robolectric; não havia aparelho ou emulador conectado nesta sessão. Capturas foram geradas com dados fictícios.

## Limitações conhecidas

Não há sincronização, exportação CSV, receitas, reembolsos/estornos, parcelas, faturas, recorrências, anexos ou consumo médio veicular. Uma despesa tem uma categoria e um pagamento. Apenas BRL. Estabelecimentos são informados pelo usuário, sem consulta automática de lojas.

O relatório temporal é um gráfico de barras por mês. Os grupos são comparados em barras horizontais, acompanhadas dos valores; não há gráficos interativos avançados ou séries sobrepostas. O nome de estabelecimento é reutilizado ignorando diferenças de maiúsculas e espaços, sem fusão automática de cadastros diferentes.

Filtros usam o fuso atual do dispositivo; data/hora de origem e fuso do lançamento são preservados. A configuração de filtros é compartilhada entre histórico e relatórios. Relatórios salvos preservam filtros, agrupamento e métrica. Não há leitura de JSON de outros apps nem mesclagem entre backups; a restauração é integral.

O banco guarda um documento validado por transação Room, com limite de 20 MB, e relatórios em memória. É uma escolha para o primeiro MVP; tabelas normalizadas, migração e protocolo de conflitos deverão preceder sincronização ou grandes históricos. Nenhuma migração histórica pode ser testada ainda, pois esta é a versão inicial do banco; falhas de abertura não acionam reset automático.

Permissão de localização e seletores de arquivos usam APIs Android, mas precisam de validação adicional em celular real. Os testes simulados não substituem testes de GPS, instalação e atualização em aparelho. Banco, JSON e cópia de recuperação não recebem criptografia adicional do Keevo.

## Publicação

Código publicado em [gabrielbr1802gcc/Keevo](https://github.com/gabrielbr1802gcc/Keevo), com descrição curta e licença GPL-3.0-only. A [release v0.1.0](https://github.com/gabrielbr1802gcc/Keevo/releases/tag/v0.1.0) contém APK release assinado e checksum SHA-256. A chave e sua configuração permanecem apenas em private/, fora do Git. Autoria dos commits usa endereço noreply do GitHub.
