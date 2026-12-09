# Estado — desenvolvimento após 0.3.1

## Entrega

A base existente foi preservada. A versão distribuída continua 0.3.1, versionCode 4. Esta rodada autoriza commit/push após validação e revisão de privacidade, sem nova release ou alteração de schema.

- Contexto Carro com veículo ativo persistente, card superior compacto, seletor e isolamento de histórico, relatórios, formulários e lembretes. Seleção explícita de múltiplos veículos continua disponível nos filtros.
- Configurações agrupadas em subpáginas. Cadastro e edição de veículos e motoristas exclusivamente nessa área; formulários e importadores apenas selecionam cadastros existentes ou encaminham ao gerenciamento, mantendo o fluxo aberto.
- Veículos com identificação, características técnicas, documentação opcional, dados financeiros e observações em seções recolhidas. Migrações não inferem marca, modelo, ano ou tipo. Arquivamento preserva vínculos históricos.
- Catálogos editáveis de motoristas, combustíveis, estabelecimentos, procedimentos e motivos. Filiais não são unificadas apenas pelo nome. Unidades incompatíveis não participam dos mesmos cálculos.
- Histórico automotivo mensal compacto com timeline, detalhes expansíveis, lembretes e indicadores compartilhados com os relatórios. Dados desconhecidos são omitidos; médias usam intervalos elegíveis entre tanques completos, incluindo parciais intermediários.
- Abastecimento com último hodômetro conhecido, combustível, cálculo decimal dos três campos, seleção inequívoca de tanque completo/parcial, posto acessível e opções secundárias recolhidas. Nenhuma pergunta sobre pneus foi adicionada.
- Serviços com múltiplos procedimentos e valores individuais dentro de um único evento financeiro. Relatórios por procedimento distribuem o mesmo total, sem dupla contagem.
- Hub original preservado com transição breve de fade, escala e deslocamento, respeitando animações desativadas.
- Importação local de JSON Drivvo, separada ou conjunta, com mapeamento de veículos existentes, prévia, confirmação, limitações explícitas, identidade de origem e reimportação idempotente. CSV preservado, com candidatos conservadores a duplicidade entre formatos e inclusão dependente de escolha explícita.

## Persistência e arquitetura

Backup lógico schema 3, com leitura dos schemas 1 e 2. Room permanece no schema físico 1: o documento Ledger é validado e gravado em transação. IDs, registros antigos, preferências, filtros e lembretes são preservados, sem migração destrutiva. Valores monetários usam unidades mínimas inteiras e conversões BigDecimal.

O importador externo está no core, independente dos componentes Compose. Alterações posteriores na origem geram conflito, sem sobrescrever edições locais. Metadados de origem distinguem volume fornecido de volume derivado. Datas históricas são preservadas; horário ausente não é apresentado como conhecido. Falha de agendamento de avisos não impede a conclusão de um lançamento já salvo.

Refinamento de UX: tipos fixos após o hub; check Salvar no header, sem botão inferior; proteção contra descarte e envio repetido; Switch booleano de tanque cheio com parcial como estado inicial; posto pesquisável e motorista/pagamento na mesma linha; uma única seção Mais opções. O card do veículo mostra marca e dados conhecidos com símbolo genérico local, abrindo diretamente a página centralizada Veículos. Configurações tem header próprio, sem controles de histórico. A lupa abre busca temporária tolerante a acentos, intersectando filtros/contexto/veículo e reutilizando a timeline.

Arquivos desta rodada: `EntryContext.kt`, `ReportPeriod.kt`, `MerchantPicker.kt`, `ExpenseEditor.kt`, `AutomotiveEditors.kt`, `CompactPickers.kt`, `HistoryReports.kt`, `DrivvoImportScreen.kt`, `Model.kt` e `KeevoViewModel.kt`.

Arquivos principais: `HistorySearch.kt`, `CompactPickers.kt`, `AutomotiveModel.kt`, `Model.kt`, `VehicleTools.kt`, `Backup.kt`, `DrivvoJson.kt`, `DrivvoCsv.kt`, `KeevoViewModel.kt`, `AutomotiveEditors.kt`, `SettingsScreen.kt`, `VehicleHeader.kt`, `AutomotiveHistory.kt`, `ExpenseEditor.kt`, `DrivvoJsonImportScreen.kt` e `EntryHub.kt`.

## Verificação

100 testes aprovados: 67 de core e 33 Android/Robolectric, sem falhas. A suíte cobre preenchimento contextual, pagamento opcional, seleção/cadastro de locais, identidade de filiais, preservação de escolhas manuais, desconto histórico e períodos Mês/Ano/Total. A suíte inclui refinamentos de interface, busca, referência histórica de hodômetro, Switch completo/parcial, seleção de posto e proteção de salvamento/descarte. Lint aprovado com zero erros e 2 avisos; assembleRelease concluído. Assinatura do APK validada e comparada com a distribuição 0.3.0: mesmo certificado. Inclui migrações, backup, arquivamento, seleção persistente, isolamento de veículos, cálculos, múltiplos procedimentos, importações, deduplicação, integridade financeira, reabertura SQLite, navegação e formulários Compose. Fixtures versionadas são sintéticas. Revisão de interface por renderização Robolectric inclui tela estreita, fonte ampliada e temas claro/escuro.

Comando de validação, usando JDK 17 e dependências locais:

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --offline --no-daemon --continue
```

Os arquivos pessoais fornecidos em References foram examinados exclusivamente para semântica e validados em memória com o importador real, inclusive importação conjunta, separada, reimportação, soma de procedimentos e round-trip de backup, sem gravar seu conteúdo no banco do aplicativo, fixtures ou documentação. Os originais são diretamente compatíveis: não foi necessário gerar arquivo consolidado/convertido. A prévia informa arredondamento de frações de centavo externas; volume derivado usa o total normalizado e preserva o original nos metadados. Consulte [o procedimento de importação](importacao-drivvo.md). Não constituem validação de instalação ou uso em aparelho físico.

## Privacidade e limites

`References/` permanece ignorado e sem arquivos rastreados; seus originais não foram modificados. Nenhum dado pessoal foi incorporado ao código ou APK. O aplicativo continua sem permissão de internet, analytics, conta ou backend. Licença GPL-3.0-only, pacote app.keevo e estratégia de assinatura preservados. Backups continuam sem criptografia adicional: devem ser guardados pelo usuário em local protegido.

Combustíveis não líquidos existem no catálogo, mas abastecimentos nessas unidades, recargas elétricas, múltiplos combustíveis, eventos integralmente gratuitos, anexos e parcelamentos complexos não são processados como abastecimentos convencionais. A prévia explica os casos recusados; importar apenas os válidos exige consentimento. Volume ausente só pode ser derivado em casos simples elegíveis, mediante opção explícita. Não há resolução automática de conflitos de origem nem fusão automática de candidatos CSV/JSON.

Imagem de veículo, horímetro operacional, sincronização e exportação CSV ficam para etapas futuras. Cadastro em milhas é possível, mas importadores sem unidade inequívoca recusam esse destino. Unidades de veículos com histórico não são reinterpretadas pelo editor. Rascunhos continuam durante o encaminhamento a Configurações; não foi implementada persistência geral de todos os formulários após encerramento do processo.

Validação manual pendente: instalação/atualização real mantendo dados, seletores de arquivos, GPS, entrega de notificações sob restrições do fabricante e acessibilidade em dispositivos diversos. Não há celular ou emulador conectado. WorkManager não garante horário exato e usa apenas quilometragem efetivamente registrada, sem projeções de autonomia.

## Rodada contextual

- Combustíveis novos são restritos aos IDs configurados e ativos do veículo; sem configuração, há atalho para Veículos. Combustível histórico removido da configuração continua visível e preservado na edição, sem ser oferecido como opção nova.
- Padrões de combustível/motorista/posto vêm do último abastecimento cronológico do mesmo veículo. Troca de veículo atualiza padrões, mantendo escolhas manuais válidas. Não há preenchimento automático de valores, volumes, hodômetro ou desconto.
- Desconto sai da interface de abastecimento e permanece no modelo/backup/importação/edição. Pagamento fica opcional pelo marcador existente unknown-import; Não informado é apresentado, mas não listado no menu. Limpar permite retornar à ausência sem escolher outra opção.
- Postos e estabelecimentos compartilham pesquisa, ordenação por uso recente, seleção e cadastro na mesma tela. A identidade existente prevalece; filiais distintas não são fundidas só pelo nome. A gravação do cadastro termina antes do retorno ao rascunho. Erros mantêm os campos e o retorno pede confirmação quando há alterações.
- Relatórios oferecem Mês/Ano/Total com navegação e filtros não temporais separados. Métricas, agrupamentos e presets antigos continuam disponíveis. Datas do histórico não são sobrescritas pela troca de período nos relatórios.

Decisões/limites: cadastro antigo sem fuelIds precisa de configuração explícita para novos abastecimentos; não se inventam combustíveis por propulsão ou apelido. Campos históricos incompatíveis não são convertidos. Períodos personalizados continuam disponíveis nos filtros recolhidos e nos presets. Sem migração de schema, nova dependência, backend, permissão de internet ou alteração da assinatura. A versão pública 0.3.1 permanece inalterada até pedido de nova release.
