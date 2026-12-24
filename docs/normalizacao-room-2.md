# Normalização Room 1 → 2

Plano apresentado antes da alteração estrutural. Base: 0.3.3/c777f4c. Sem mudança
na versão do aplicativo, interface, domínio ou formato de backup (4, leitores 1–4).

## Decisões e consequências

- Tabelas tipadas para as entidades atuais e seus vínculos, com FKs, índices,
  centavos INTEGER e quantidades decimais TEXT. Listas mantêm posição explícita.
- Ledger permanece como fachada para não reconstruir interface/importadores.
  Atualizações comparam projeções e gravam somente linhas alteradas. A leitura
  completa do Ledger permanece nesta etapa; consultas paginadas ficam futuras.
- Preferências e filtros locais ficam separados de despesas/catálogos. Filtros de
  presets também têm vínculos explícitos; o marcador none é preservado.
- Dois slots internos representam estado ativo e a única recuperação anterior
  à restauração já existente. Não são usuários, residências ou conjuntos de sync.
  Restauração copia estado anterior e substitui ativo na mesma transação SQLite;
  falha reverte ambos. Nenhum JSON vivo é necessário para esses estados.
- A tabela original ledger torna-se legacy_ledger, imutável pelo fluxo normal e
  sem fallback automático. O documento original serve apenas como referência
  privada da migração. A antiga cópia before-restore.json continua legível quando
  não houver recuperação relacional; não é alterada nem apagada.
- Não existem tabelas de receitas, parcelas/faturas, templates recorrentes, anexos,
  revisões, outbox ou servidor. FKs de pagamentos e eventos permitem evoluções
  posteriores sem antecipar regras financeiras ainda não implementadas.

## Migração e validação previstas

1. Abrir documento antigo e validar antes de copiar; documento inválido interrompe
   a atualização. Banco físico antigo sem documento recebe somente o estado inicial
   que a versão anterior criaria, sem inventar registros históricos.
2. Criar estrutura relacional, inserir pais e dependentes preservando todos os
   campos/IDs/ordens. Executar verificação de FKs e comparação integral do Ledger,
   incluindo soma financeira, antes de concluir a transação de upgrade do Room.
3. Renomear/preservar documento original. Nunca fallbackToDestructiveMigration.
   Falhas em qualquer etapa devem deixar versão física 1 e documento intactos.
4. Testar bancos preenchidos 1 contendo backups lógicos 1–4; equivalência completa,
   relatórios, médias, metadados, relações arquivadas e importação idempotente.
5. Testar rollback de escritas/restauração em vários checkpoints, erro SQL, corrupção,
   duas instâncias concorrentes e reabertura. Confirmar ausência de regravação de
   despesas quando somente preferências mudam.

Normalização remove o limite JSON de 20 MiB das escritas locais. O limite de
importação/exportação dos backups continua em vigor. A recuperação relacional não
depende desse limite. Migração e recuperação exigem espaço para cópias/transações;
falha de escrita deve preservar dados, sem limpeza como mecanismo de recuperação.
Não há suporte a downgrade do banco 2 para APK que conheça somente Room 1.

## Estrutura implementada

| Dados atuais | Tabelas |
| --- | --- |
| Controle interno e referência da migração | storage_slots, legacy_ledger |
| Cadastros | categories, payments, fuels, drivers, service_types, reasons |
| Veículos e suas listas | vehicles, vehicle_fuels, vehicle_tanks |
| Estabelecimentos e setores | merchants, merchant_sectors |
| Evento financeiro e seus detalhes atuais | expenses, service_items, external_sources |
| Lembretes existentes e mapeamentos de importação | reminders, vehicle_mappings |
| Preferências e relatórios locais | local_preferences, local_filters, filter_categories, filter_payments, filter_merchants, filter_vehicles, report_presets |

São 25 tabelas. Despesa continua um único evento financeiro, inclusive manutenção;
os procedimentos não viram despesas independentes. Campos escalares de combustível
permanecem no evento, pois separá-los numa tabela 1:1 não acrescentaria uma relação
necessária nesta etapa. Volume, preço e hodômetro continuam TEXT decimal; centavos
são INTEGER/Long. Coordenadas continuam Double no domínio e no JSON. As colunas
usam texto decimal reversível para conservar inclusive o sinal de zero, que SQLite
REAL perderia. O core permanece independente de Room/Android.

A chave física inclui slotId para separar ativo (0) de recuperação (1); IDs de
veículos, despesas, itens e outros cadastros permanecem os mesmos no domínio e no
backup. Consultas financeiras devem sempre selecionar o slot ativo: a recuperação
não participa de relatórios, totais ou exportação. FKs compostas incluem esse slot,
impedindo referências acidentais entre ativo e recuperação.

Cada lista possui position; conjuntos mantêm suas referências, e os marcadores
none de filtros ficam em flags sem inventar cadastros. Cada preset tem filtro
próprio. Identidades de procedimentos valem dentro do evento, não globalmente.
Metadados de origem preservam todos os campos, inclusive totais/volumes originais,
precisão textual, flags de derivação, datas e nomes de origem já sanitizados.

FKs usam NO ACTION, com verificação diferida até o fim da transação. Não há cascata
que apague histórico. As escritas executam foreign_key_check antes do COMMIT, além
da validação de domínio. Triggers monetários impedem frações REAL, negativos fora
do contrato, valores acima do limite e moeda incompatível. A soma dos procedimentos
continua sendo validada pelo domínio, pois não deve ser testada em estados
intermediários da gravação de um agregado.

A migração lê o documento antigo em blocos Unicode por substr, evitando transportar
um JSON de vários MiB numa única CursorWindow. A comparação integral ocorre depois
da cópia, e o original é renomeado, não reserializado. JSONs legados 1/2 sem catálogo
de combustível recebem timestamps de defaults baseados em exportedAt; timestamps
fornecidos permanecem intactos. Isso elimina o antigo default variável a cada leitura.

Schema2Sql contém DDL versionado, inclusive os triggers. O JSON exportado pelo Room
continua versionado como contrato das tabelas/índices/FKs; o Room não exporta os
triggers nesse arquivo. Testes comparam também os objetos SQL efetivos entre banco
novo e migrado. Mudanças futuras precisam preservar o contrato histórico da migração.

## Limites e recuperação

- Nenhuma recuperação ocorre silenciosamente a partir de legacy_ledger. A cópia é
  privada ao app, permanece após gravações e exige política explícita de remoção
  futura. Não substitui backup externo e não é incluída no JSON exportado.
- Uma restauração bem-sucedida mantém somente o estado ativo anterior no slot 1.
  Uma restauração que falha preserva ativo e recuperação anteriores, inclusive a
  ausência de recuperação quando nunca houve restauração bem-sucedida.
- before-restore.json é apenas fallback de compatibilidade quando o slot 1 não
  existe. Uma recuperação relacional inválida não é escondida pela leitura do
  arquivo antigo. Nenhum arquivo legado é alterado durante upgrade/restauração.
- Documento antigo corrompido ou inconsistente impede o upgrade e permanece no
  banco 1. Não há reparo automático, limpeza, reconstrução de dados ou reinstalação
  como solução. O estado preservado permite diagnóstico e nova tentativa segura.
- Esta etapa mantém a fachada Ledger e sua leitura completa. Não promete consultas
  SQL paginadas ou ganhos de desempenho medidos em aparelho; elimina serialização
  e regravação do documento inteiro em cada alteração e limita os writes a deltas.
- SQLite/Room continua privado ao app, sem criptografia adicional do Keevo. A cópia
  de migração e a recuperação têm os mesmos cuidados de privacidade do banco ativo.

## Evoluções futuras sem tabelas antecipadas

Receitas terão regras próprias; despesas atuais permanecem positivas, sem usar
valores negativos para simular receitas. Parcelamentos/faturas poderão referenciar
pagamentos e eventos estáveis, mas nenhuma obrigação financeira ou total duplicado
foi introduzido. Lembretes com repeatDays continuam lembretes: não são templates de
recorrências financeiras. Anexos documentais continuarão exigindo armazenamento
privado de arquivos e metadados, com contrato próprio de recuperação; não há BLOBs,
URIs ou tabelas de anexos nesta implementação. Essas evoluções exigirão propostas,
migrações e versões lógicas próprias quando forem solicitadas.

## Verificação executada

A suíte offline com JDK 17 passou com 77 testes de domínio e 73 testes Android
em Robolectric. Os testes de migração criam um banco físico 1 a partir do schema
Room versionado, abrem pelo builder de produção e verificam todos os campos após
a atualização e reabertura. O schema novo e o schema migrado têm os mesmos objetos
SQLite, incluindo os triggers monetários.

Foram verificadas migração e restauração de JSONs 1–4, equivalência de relatórios e
consumo, vínculos arquivados, reimportação Drivvo CSV/JSON, documento Unicode maior
que uma janela de cursor e recuperação acima do limite de exportação. Os testes
injetam falhas em migração, escrita e restauração. Um limite de páginas SQLite
aplicado à conexão transacional também provoca SQLITE_FULL em banco sintético,
com preservação dos dados e nova tentativa após reabertura. A atualização de uma
instalação existente em aparelho físico ainda não foi testada.

```sh
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
```

A compilação de desenvolvimento passou. O lint teve zero erros e cinco avisos já
registrados na 0.3.3. Esta validação foi local.

```sh
./android/gradlew -p android :app:lintDebug :app:assembleDebug --offline --no-daemon
```
