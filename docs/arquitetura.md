# Arquitetura proposta

A [auditoria de armazenamento](auditoria-armazenamento.md) registra o diagnóstico
sobre Room 1 e as propostas para uma futura sincronização.

## Desenvolvimento após 0.3.3: Room 2

A normalização foi autorizada e implementada na branch de desenvolvimento, conforme
[plano e contrato Room 2](normalizacao-room-2.md). O schema físico passa de 1 para 2;
backup lógico 4/leitores 1–4, interface e domínio financeiro permanecem. A auditoria
anterior continua como diagnóstico histórico, não como estado atual da persistência.
Sem publicação de release ou implementação de sincronização nesta etapa.

## Plataforma e limites

Prioridade inicial: Android nativo, Kotlin, Compose, Room/SQLite, coroutines e serialização JSON. Base implementada e compilada com as versões compatíveis do ambiente, também usadas pelo app de referência. Não se afirma que sejam as versões mais recentes. App plenamente funcional sem servidor. Domínio puro não depende de Android; repositórios isolam armazenamento; adaptadores cuidam de localização e arquivos. Preferências locais separadas do domínio financeiro. Evitar camadas sem uso concreto.

## Modelo inicial

| Entidade | Conteúdo essencial |
| --- | --- |
| Space | ID estável, tipo Casa/Carro, nome, arquivamento |
| Category | ID, espaço, grupo, nome, categoria pai opcional, arquivamento |
| Vehicle | ID, apelido, arquivamento; sem placa obrigatória |
| PaymentMethod | ID, tipo, apelido, cor e final de cartão quando aplicável |
| Merchant | ID, nome exibido e chave de comparação; endereço opcional |
| Expense | ID, espaço, categoria, valor em centavos, moeda, ocorrência com offset, fuso quando disponível, pagamento opcional, estabelecimento/veículo opcionais, descrição |
| ExpenseLocation | Coordenadas opcionais e origem manual/GPS; sem localização inferida silenciosamente |
| FuelDetails | Despesa vinculada, volume decimal exato, hodômetro, combustível e tanque completo |
| ReportPreset | Filtros, métrica e agrupamento versionados |

Entidades mutáveis têm createdAt/updatedAt e identificadores gerados no dispositivo. Categoria, veículo e pagamento usados não devem ser apagados em cascata. Arquivamento preserva leitura e filtros históricos. Modelo de alteração/exclusão para sincronização será decidido antes de implementar o protocolo; IDs estáveis desde o início evitam amarrar dados a IDs locais do SQLite.

Uma compra pode futuramente conter itens de categorias diferentes. Até lá, uma despesa tem uma categoria; não oferecer rateio fictício. Se houver rateio, a soma das partes deve ser exatamente o valor total. Moedas diferentes nunca são somadas sem conversão explícita.

## JSON e migrações

Envelope proposto: format, schemaVersion, appVersion, exportedAt e data. data inclui espaços, categorias, veículos, pagamentos, estabelecimentos, despesas e preferências portáveis. Não exportar tokens, chaves, caminhos locais ou preferências exclusivas do dispositivo.

Formato tem evolução independente do schema Room. Definir schema e limites ao implementar, usando IDs estáveis, datas ISO 8601, moeda e inteiros para dinheiro. Validar tipos, IDs duplicados, relações, limites de tamanho, latitude/longitude e enums antes de gravar. Recusar versões futuras incompatíveis com mensagem útil; migrar versões antigas explicitamente.

MVP: restauração integral, com prévia das quantidades e confirmação da substituição, backup de segurança e transação única. Falha preserva o banco anterior. Não chamar restauração de mesclagem. Mesclagem futura precisa de política de IDs/conflitos e não pode duplicar importações. Arquivo sintaticamente válido ainda pode conter relações inválidas.

Exportar schema Room, implementar migrações explícitas e testar com bancos de versões anteriores. Nunca usar fallback destrutivo. Atualização normal não deve exigir exportação manual: JSON é recuperação e portabilidade adicionais.

## Consultas e gráficos

Um contrato compartilhado de filtros deve alimentar totais, séries, agrupamentos e detalhamento. Valores são derivados da mesma seleção, com política explícita de exclusão/estorno. Estabelecimentos usam IDs, não agrupamento ingênuo por texto ou coordenadas. Renomear não deve fragmentar relatórios; fusão de estabelecimentos exige prévia.

Relatórios usam tempo da ocorrência, não createdAt. Consultas devem definir fuso e intervalos. Testar fronteira de mês, compra retroativa, estabelecimento ausente e filtros vazios. Exportação CSV futura consome o mesmo contrato.

## Sincronização privada em desenvolvimento

O servidor JVM é um projeto Gradle próprio em `server/` e reutiliza `android/core`.
A API v1 usa identidade de conjunto, credencial individual, revisão por agregado,
outbox, recibos, tombstones e histórico incremental. Room 3 adiciona somente o
estado de sincronização à base Room 2. Consulte [contrato e limites](sincronizacao-privada.md).

## Planejamento original de sincronização

Não construir backend nesta etapa. Preparar limites de repositório e IDs independentes do banco. Antes de sincronizar: definir escopo da casa compartilhada, autenticação, autorização entre membros, criptografia em trânsito/repouso ou ponta a ponta conforme modelo de ameaça, revogação, exclusão, conflitos e retenção.

Desenho provável: fila de alterações e tombstones, tentativas idempotentes, retomada offline e indicação de estado. Relógio do dispositivo e “última escrita vence” não bastam para resolver toda colisão financeira. Preservar alterações conflitantes para revisão quando necessário. Versionar protocolo e testar dois dispositivos, exclusão concorrente, repetição de envio e reconexão. Nenhuma chave de servidor embutida no APK.

## Artefatos públicos

Usar fixtures inventadas sem endereços reais. Excluir banco, backups, anexos, logs sensíveis, arquivos de assinatura, local.properties e ambientes locais. Rever manifesto, permissões, backup Android e conteúdo do APK. Publicar licença e instruções de build antes de afirmar que o projeto é open source. Guardar chave de assinatura fora do Git; sua perda pode impedir atualizações compatíveis.

## Decisões da versão 0.1.0

O módulo core contém modelos serializáveis, dinheiro, filtros e backup. O app usa Compose e um LedgerStore com Room. Nesta primeira versão, a tabela ledger armazena um documento JSON validado como unidade transacional; a versão do documento é independente da versão Room. Esse desenho favorece integridade de restauração e desenvolvimento inicial, mas reescreve o documento em alterações e calcula relatórios em memória. Limite atual de backup: 20 MB. Antes de grandes históricos ou sincronização, migrar explicitamente para tabelas normalizadas, preservando os IDs e testando bancos existentes. Não adicionar sincronização diretamente sobre o blob.

Casa e Carro são enumerações estáveis neste MVP, não cadastros de múltiplas residências. Categorias, pagamentos, veículos e estabelecimentos têm IDs estáveis. createdAt é preservado nos lançamentos e updatedAt nas entidades editáveis. Não há tombstones nem protocolo de sincronização ainda.

O banco local usa a proteção de armazenamento privado do Android; não há criptografia adicional do banco. Arquivos JSON exportados e a cópia interna anterior à restauração não são criptografados. O app não pede permissão de internet e exclui backup/transferência automática pelo Android. O usuário pode exportar manualmente para um provedor de arquivos de sua escolha.

A versão 1 do JSON requer envelope e conjuntos completos. until é a última data inclusiva da interface, convertida a limite temporal exclusivo no dia seguinte. Cálculos e lista usam o fuso atual do dispositivo; o lançamento preserva offset e fuso de origem. Filtragem é compartilhada entre relatórios e histórico. Cadastros arquivados continuam nos relatórios históricos.

A chave de assinatura própria reside em private/, ignorado pelo Git. O APK de distribuição é release assinado; debug é somente para desenvolvimento. A chave não deve ser substituída em próximas versões. Fazer backup privado do diretório private/; a perda da chave impede atualizar instalações assinadas com ela.

Referências de compatibilidade consultadas: [AGP 8.9](https://developer.android.com/build/releases/agp-8-9-0-release-notes), [Room](https://developer.android.com/jetpack/androidx/releases/room), [Compose/Kotlin](https://developer.android.com/jetpack/androidx/releases/compose-kotlin) e [permissões de localização](https://developer.android.com/develop/sensors-and-location/location/permissions).

## Atualização 0.2.0

Space.HOME continua no JSON e nos IDs para não quebrar a 0.1.0, mas o rótulo público é Despesas. EntryKind separa HOME/FUEL/SERVICE/FOOD/OTHER; registros antigos sem entryKind são interpretados pelos campos e categoria existentes. A categoria Outras é acrescentada na migração de JSON 1 quando ausente. O formato de backup passa a schemaVersion 2; o schema físico Room permanece 1, pois sua tabela não mudou. Não há reset do banco.

Novos campos opcionais: entryKind, unitPrice decimal, missedPrevious e importKey nos lançamentos; reminders no Ledger; veículo preferido e autorização de avisos nas preferências. ID, dados e preferências da 0.1.0 são preservados. Importação CSV é acrescentada dentro de uma transação de atualização, com revalidação do estado atual para não sobrescrever alterações posteriores à prévia. Fingerprints SHA-256 usam conteúdo normalizado e veículo, não nome de arquivo ou ordem de linhas. Ocorrências idênticas dentro de um mesmo arquivo recebem sufixo de ocorrência para preservar compras legítimas iguais; reimportar o mesmo conjunto continua idempotente. A edição de um registro importado mantém sua chave de origem; uma exportação de origem com conteúdo alterado é tratada como novo registro, sem reconciliação automática.

O parser CSV é local, sem dependência de biblioteca ou API Drivvo: suporta aspas escapadas, separadores vírgula/ponto-e-vírgula/tab, BOM, CRLF, campos multilinha e limites de tamanho. O adaptador Android tenta UTF-8 estrito e fallback Windows-1252. Cabeçalhos PT/EN são associados por aliases e podem ser ajustados. Ordem de datas e decimal são escolhidas pelo usuário. Registros com moedas/unidades não suportadas, múltiplos combustíveis, custo zero ou estruturas inválidas são relatados antes da confirmação, não convertidos silenciosamente. CSV com estrutura ainda não reconhecida exige adaptação futura; não se afirma compatibilidade com todas as versões do Drivvo. Validação usa exemplos sintéticos, sem arquivo pessoal do usuário.

Médias usam distância e litros de intervalos full-to-full; abastecimentos parciais intermediários contam, o primeiro tanque não. Hodômetro ausente, regressivo/igual ou missedPrevious reiniciam a janela. km/dia é informação histórica dos mesmos intervalos, não previsão do hodômetro atual. Campos de combustível trabalham com BigDecimal; dinheiro permanece em centavos. A interface usa os dois últimos campos editados como entradas e deriva o terceiro, com arredondamento HALF_UP (2 casas no total, 3 em preço/volume).

Reminders aceitam data inclusiva e/ou hodômetro-alvo; quando ambos existem, vale a primeira condição atingida. O km é a leitura mais recente registrada e não futura. Um lembrete de calibragem, sem flags nos abastecimentos, é criado após uso/importação de um veículo, com ID estável, padrão 30 dias. Desativá-lo não o recria ao salvar novamente. Repetição por dias é reagendada pela ação de adiamento/conclusão; não há repetição silenciosa de notificações vencidas.

WorkManager 2.10.1, compatível com o toolchain atual, verifica vencimentos aproximadamente a cada 24 horas e após alterações quando avisos estão habilitados. POST_NOTIFICATIONS só é pedido por ação explícita no Android 13+. Sem horário exato. Um registro privado local, fora do backup financeiro, evita notificar o mesmo vencimento repetidamente. O conteúdo da notificação é genérico e abre Lembretes. WorkManager acrescenta permissões de agendamento/boot; a permissão INTERNET continua ausente. Fonte: [WorkManager](https://developer.android.com/jetpack/androidx/releases/work) e [permissão de notificações](https://developer.android.com/develop/ui/compose/notifications/notification-permission).

Referência funcional consultada para exportação e médias: [FAQ oficial do Drivvo](https://www.drivvo.com/pt-BR/faq/). Implementação independente, sem usar automação contra serviço Drivvo, código, marca ou arquivos privados.

## Evolução automotiva 0.3.0

Mantidos Kotlin/Compose, core independente, LedgerStore/Room e limite de 20 MB. Schema JSON 3 acrescenta cadastros e dados de origem; schemas 1/2 continuam decodificados com defaults, IDs/eventos/preferências/filtros/lembretes preservados. Schema físico Room continua 1: tabela/documento não mudou. Versão do aplicativo e chave não são alteradas nesta implementação local.

AutomotiveModel.kt contém VehicleType/Propulsion/DistanceUnit, Driver, Fuel/FuelUnit, ServiceType, ServiceItem, Reason, VehicleMapping e ExternalSource. Vehicle/Merchant/Expense recebem campos opcionais compatíveis. Veículos antigos continuam sem marca/modelo/ano quando desconhecidos. Unidades de combustível referenciado permanecem estáveis; distância da despesa e do lembrete é explícita. Quantidades/preços são strings decimais e dinheiro é Long em centavos; coordenadas podem usar Double.

Automotive.effectiveFilters aplica o veículo ativo quando Carro não possui seleção explícita. Selecionar/cadastrar um veículo em Despesas não injeta filtro automotivo no histórico doméstico. Após salvar lançamento em outro espaço, o contexto acompanha o espaço/veículo salvo. Arquivamento preserva IDs e vínculos. A seleção persiste no Ledger, não só no estado Compose.

AutomotiveMetrics e FuelStats são a fonte comum da timeline e relatórios. Segmentos carregam IDs participantes para impedir médias através de registros excluídos por filtros. Combustível/unidade incompatível quebra o intervalo. Distribuição de procedimentos usa itens internos sem acrescentar o evento novamente. Distância/custo/médias desconhecidos são null; metodologia está em produto.md.

Configurações é organizada em subpáginas. AutomotiveEditors concentra veículos/motoristas/catálogos; outros fluxos recebem callbacks de navegação, nunca callbacks de criação de veículo/motorista. Sobreposição da gestão mantém o editor/importador montado e seu rascunho. VehicleHeader usa texto com ellipsis para evitar sobreposição com contexto e ações; a 0.3.1 substitui o menu intermediário por acesso direto à página Veículos. Imagem de veículo e horímetro não foram implementados.

DrivvoJson lê somente arquivos locais. Documentos externos não são modelos de backup. Leitura recursiva limitada encontra id_abastecimento/id_servico sem depender do nome de arquivo. Identidade por provedor/escopo/tipo/veículo/id_unico (ou ID) e fingerprint canônico. Fonte alterada nunca substitui registro existente: vira conflito. Mapeamentos persistem; dois veículos de origem no mesmo destino exigem consentimento. Driver existente pode ser associado, nenhum veículo/motorista é criado. Pagamento explícito é preservado como cadastro seguro (Pix/dinheiro reconhecidos, demais sem adivinhar cartão); sequências longas de dígitos são mascaradas. Dados originais relevantes e status de volume derivado acompanham ExternalSource.

Serviços importados mantêm itens, identidade individual, tipo e soma validada. Postos/locais preservam endereço/coordenadas e identidade de origem; sem ID inequívoco, correspondência exige combinação de nome normalizado, endereço e coordenadas. CSV/JSON apenas apontam candidatos por conteúdo, sem fundir automaticamente eventos iguais. Decisão e importação parcial são explícitas. ViewModel reavalia a prévia dentro da atualização transacional para não sobrescrever mudanças posteriores.

Os JSONs pessoais, disponibilizados posteriormente, foram usados somente para estudo semântico com verificador temporário em memória fora do projeto. A prévia foi exercitada localmente com destinos sintéticos, sem gravar Ledger, banco ou backup e sem imprimir registros, identificadores, coordenadas ou valores financeiros. A reexecução em memória foi idempotente. Nenhum dado desses arquivos foi copiado para testes, documentação ou artefatos. A relação de divisão/arredondamento também foi conferida no exemplo tabular da referência PDF. Isso não valida todos os casos possíveis do Drivvo: a derivação permanece opt-in, restrita a casos simples; descontos/parcelamento/múltiplos combustíveis/recargas/médias separadas/anexos são recusados quando não suportados.

## Refinamento 0.3.1

Sem novo schema: backup lógico 3 e Room físico 1 preservados. `HistorySearch` intersecta `Reports.select` e normaliza caixa/acentos; histórico genérico e timeline automotiva usam a mesma seleção, sem persistir o texto da busca nem alterar filtros salvos. `Reminders.odometerBefore` fornece a referência histórica do editor, independente da leitura atual usada nos lembretes.

Formulários têm um único caminho de salvamento acionado pelo header, trava local imediata e estado de operação do ViewModel. Lembretes fecham somente após persistência concluída. Descarte de rascunho modificado exige ação explícita. Configurações encapsula seu header e reutiliza a página Veículos nas rotas diretas. Não foram adicionadas dependências ou permissões de rede.

O importador JSON informa normalização de frações de centavo; preserva o valor fornecido em ExternalSource e deriva volume elegível a partir de centavos normalizados. Os arquivos originais podem ser selecionados sem conversão. Estudos privados ocorreram somente em memória, sem fixtures ou dados de conta em documentação/artefatos.

## Refinamento contextual 0.3.2

`EntryContext` concentra combustíveis configurados, padrões por veículo e ordenação/reutilização de estabelecimentos. `MerchantPicker` reutiliza `MerchantEditor` embutido na mesma tela para evitar camadas de diálogos. Criar local é uma transação independente; o rascunho só recebe o ID confirmado. Equivalência reutiliza o estabelecimento existente e preserva vínculos; seleção por ID tem precedência sobre comparação textual na gravação.

`EntryPayments` reaproveita unknown-import/UNKNOWN para ausência. Apenas no salvamento manual sem pagamento adiciona esse marcador se necessário, antes da validação e na mesma transação. Modelos, IDs antigos e schemas lógico 3/físico 1 permanecem. Label Não informado é apresentação, sem alterar o nome de origem armazenado. O desconto de abastecimento é preservado no domínio, sem campo editável.

`ReportPeriod` deriva datas inclusivas de Mês/Ano/Total e conserva filtros não temporais. O período da tela de relatórios não sobrescreve datas do histórico. Presets guardam o filtro efetivamente usado; presets antigos com período personalizado continuam aplicáveis. Não há novos gráficos, dependências, permissões ou serviços de rede.

## Pós-0.3.2

`Merchant.sectors: Set<EntryKind>` e `Expense.description: String` são opcionais. `MerchantCatalog` compõe associações explícitas e evidências de tipo/lançamentos, restringe os seletores e produz seções de gestão; consultas não modificam registros. Novos vínculos associam setor ao cadastro existente. Um local multiuso permanece um ID, ainda que exibido em mais de uma seção. Busca filtra uma lista contextual já ordenada/memoizada.

Backup lógico 4 identifica os novos campos e o agrupamento automotive de presets; schemas 1, 2 e 3 são lidos com defaults vazios. Dados financeiros, IDs, observações, reasonId, filtros e importações permanecem. Room físico continua 1, pois o documento Ledger usa a tabela existente. Novos backups 4 não são destinados aos APKs antigos que só entendem até 3. Versão Android/identificador/assinatura não foram alterados.

`PositionCapture` isola a captura pontual Android e compartilha permissão/erro entre despesa e cadastro. `LocalPositionAccess` permite testar resultados concedido/negado/indisponível sem sensores reais. A despesa atualiza somente suas coordenadas; atualização permanente exige salvar explicitamente MerchantEditor. Posição capturada manualmente não é substituída por autofill de outro veículo/local. O listener é removido após resultado/cancelamento/timeout.

`ValuePaymentRow` encapsula valor/total calculado e pagamento com fallback. Outras usa description separado de note; motivo deixa a UI, mantendo a referência persistida. `ReportCharts` agrega meses e proporções a partir da mesma lista selecionada; `MonthlyExpenseChart` usa LazyRow e barras Compose, sem biblioteca externa ou cálculos a cada frame. Agrupamento automotive conta cada evento uma vez, preservando a distribuição por procedimentos como alternativa independente.

## UX 0.3.3

Sem migração: Room físico 1 e backup lógico 4, leitura de 1–4. O único metadado de
backup atualizado é appVersion. SpendingReports agrega eventos uma única vez,
preservando centavos Long; frações/Double só determinam geometria do Canvas.
Distribuição usa categoria/grupo e espaço reais; procedimentos continuam no evento.

ReportFiltersSaver preserva filtros da tela no estado Android, separado de
Ledger.filters. SaveableStateHolder retém estado das abas ao visitar Ajustes.
Configurações substitui o Scaffold principal e trata seus próprios insets;
atalhos de gerenciamento continuam usando a mesma página em diálogo de tela inteira.
PaymentColorPicker usa APIs existentes Android/Compose HSV/Canvas e mantém ARGB.
Nenhuma biblioteca, API de mapas ou permissão de rede foi acrescentada.
