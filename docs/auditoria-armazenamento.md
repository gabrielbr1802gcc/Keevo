# Auditoria de armazenamento e proposta para sincronização privada

Estado: proposta para revisão, não implementada. Base auditada: commit d0ad04c,
app 0.3.2/code 5, Room físico 1, backup lógico 4. Esta etapa não altera banco,
modelos, versão, permissões, assinatura ou comportamento do app. Não inclui backend.

## 1. Diagnóstico confirmado no código

- `LedgerStore.kt` define uma tabela `ledger(id, json)` e utiliza somente a linha 1.
  Carregamento, transformação e restauração usam `withTransaction`; um Mutex por
  instância também serializa operações. Portanto já existe atomicidade SQLite
  para a escrita do documento; o problema não é ausência de transações locais.
- Cada alteração lê, desserializa, valida e reescreve o Ledger inteiro. O formato
  de persistência usa o mesmo envelope de backup e seu limite de 20 MiB. Um
  histórico que ultrapasse esse limite impede novas gravações, não só exportações.
  Listas, filtros e relatórios são processados em memória; validações com buscas
  repetidas em listas também precisam de medição antes de históricos maiores.
- IDs são strings estáveis: novos registros normalmente recebem UUID, mas existem
  IDs predefinidos e identidades de importação. Não converter IDs antigos para UUID.
  `updatedAt` vem do relógio local, não é revisão nem ordem global de alterações;
  alguns modelos, como ServiceType e Reason, nem possuem esse campo.
- `Backups.validate` verifica IDs, referências, moedas, limites, coordenadas e soma
  dos procedimentos. Essas garantias estão no domínio, não em FKs do SQLite.
  Dinheiro usa Long em centavos; quantidades/preços usam strings decimais/BigDecimal.
- `KeevoViewModel.deleteExpense` remove definitivamente a despesa da lista. Não
  existem tombstones, revisões, outbox, cursor incremental ou resolução genérica
  de concorrência. Arquivamento de catálogos é um conceito diferente de exclusão.
- Preferences, Filters e ReportPreset estão junto aos registros no Ledger.
  A documentação inicial fala em separação de preferências, mas a persistência
  atual ainda não a realiza. Notificações têm também estado privado de entrega.
- Relatórios usam por padrão o fuso do dispositivo, embora os eventos preservem
  offset/fuso de origem. Dois aparelhos com fusos distintos podem agrupar o mesmo
  evento em dias/meses diferentes. Definir calendário de relatório explícito antes
  de prometer resultados idênticos entre dispositivos, sem reescrever datas antigas.
- Origem/fingerprint do Drivvo e mapeamento de veículos permitem deduplicação de
  importação; não substituem identidade, revisão e idempotência de sincronização.
- O schema físico exportado é somente o 1. O leitor de backup aceita schemas 1–4;
  a migração lógica do 1 acrescenta a categoria Outras quando necessário e defaults
  preservam campos antigos. Não há migração física relacional implementada.
- Restauração substitui o documento validado em transação e mantém uma única
  cópia anterior em `noBackupFilesDir`. Usa arquivo temporário, fsync e rename.
  A troca do arquivo e o commit SQLite não são uma transação única entre recursos:
  uma interrupção pode deixar a cópia atualizada sem a restauração ter sido
  confirmada. Isso não demonstra perda do banco, mas exige testes de falha.
- Banco e recuperação ficam privados ao app; não há criptografia adicional Keevo.
  Exportação JSON é legível por quem receber o arquivo. Backup/transferência
  automática Android está desabilitado; desinstalação não preserva a cópia interna.
- Não há anexos implementados. O importador JSON recusa registros com anexos em vez
  de baixar arquivos ou fingir preservá-los. O manifesto não pede INTERNET.

## 2. Riscos e prioridades

| Prioridade | Risco | Consequência para o desenho |
| --- | --- | --- |
| Alta, antes de sincronizar | Documento completo como unidade de alteração | Conflitos entre compras independentes e transferência desnecessária de todo o histórico |
| Alta, antes de sincronizar | Exclusão física e relógios locais | Ressurreição de registros, perda de mudanças ou escolha incorreta de vencedor |
| Alta, antes de sincronizar | Preferências e dados compartilhados misturados | Um dispositivo pode alterar indevidamente a experiência do outro |
| Alta, antes de sincronizar | Restauração integral sem identidade de conjunto | Um backup antigo pode sobrescrever mudanças ou reenviar exclusões já resolvidas |
| Média, já no uso local | Limite de 20 MiB e leitura/escrita integral | Crescimento de memória, latência e eventual bloqueio de novas gravações |
| Média | Recuperação de um único estado, privada ao app | Não substitui backup independente nem recuperação após perda do aparelho |
| Média | Integridade relacional apenas em validação de documento | Toda futura rota de escrita precisa manter as mesmas invariantes |

Esses riscos não significam que a versão atual precise ser substituída imediatamente.
Ela é adequada ao uso local atual; não recomendo conectar uma API diretamente ao blob.

## 3. Armazenamento recomendado

### Registros relacionais

Manter Room/SQLite no Android, core Kotlin/JVM e Compose. Introduzir repositórios
com operações de domínio concretas, reaproveitando Ledger como representação de
compatibilidade/exportação durante a transição. Evitar substituir a arquitetura
inteira ou impor uma montagem completa do Ledger em toda gravação futura.

Tabelas propostas: conjunto de dados; despesas; detalhes de abastecimento;
procedimentos de manutenção; categorias; pagamentos; veículos; combustíveis;
motoristas; estabelecimentos; tipos de serviço; motivos legados; lembretes;
origens e mapeamentos de importação. Relações N:N explícitas para combustíveis do
veículo e setores do estabelecimento. Preservar ordem e IDs dos procedimentos.
Metadados de importação podem usar estrutura auxiliar ou JSON versionado limitado,
sem recolocar o conjunto financeiro inteiro em um documento.

Cada instalação começa com um conjunto local. A futura associação ao conjunto
compartilhado exige fluxo explícito: não unir dois bancos existentes automaticamente.
Identidade sincronizada: conjunto + tipo de entidade + ID existente. IDs de catálogo
predefinidos podem coincidir entre instalações; nomes iguais não provam identidade.

FKs e índices para vínculos, ocorrência, veículo e origem externa; sem apagar
histórico em cascata. Manutenção e seus procedimentos formam um agregado: gravação,
revisão e conflito do evento completos, com um único valor financeiro. Itens não
viram novas despesas. Campos legados, desconto e reasonId continuam armazenados.
Centavos permanecem INTEGER/Long; quantidades exatas não viram REAL/Double. Coordenadas
podem continuar como ponto flutuante. Relatórios continuam usando as mesmas regras
de domínio; mudar consultas exige testes de equivalência de filtros, datas e totais.

### Dados locais e compartilhados

- Compartilhados: eventos, catálogos, vínculos, origem de importação e, mediante
  definição de produto, lembretes financeiros/manutenção e suas conclusões.
- Locais por dispositivo: tema, ocultação de valores, tela/contexto/veículo ativo,
  filtros temporários, motorista padrão, permissões, preferências/estado de entrega
  de notificações, rascunhos e configuração de conexão.
- Presets de relatório ficam pessoais inicialmente; compartilhamento exige decisão
  explícita. Antecedência de aviso é local; vencimento do lembrete é dado de domínio.
- Credenciais e chaves ficam fora do Ledger, do backup financeiro e da outbox.

Preferências podem ficar em tabelas locais ou armazenamento de preferências já
adequado ao app. Não é necessário adicionar outra biblioteca só para separá-las.

### Backups JSON

Manter o formato lógico portátil e leitores 1–4, independentemente da versão Room.
Normalizar o banco não exige, por si só, alterar o backup 4. Uma mudança no conteúdo
exportado exige versão própria e adaptadores explícitos, não um dump de tabelas.

Gerar exportação de um snapshot transacional consistente. Continuar validando
antes de restaurar, com limites de entrada e sem substituição parcial. Separar
limite de transporte/backup do limite do banco; avaliar parsing incremental com
medição, sem simplesmente remover limites de recursos.

Backup não é protocolo de sincronização. Futuramente, restaurar um aparelho pareado
exigirá reconciliação ou restauração em conjunto isolado, com confirmação; nunca
reutilizar silenciosamente cursor, credenciais ou operações antigas da outbox.
Identidade/geração do conjunto e versão do protocolo são distintas do schema JSON.
Uma soma de verificação pode detectar corrupção acidental, mas não autentica o
autor. Eventual proteção adicional deve usar ferramentas/bibliotecas estabelecidas.

### Anexos, somente se aprovados posteriormente

Arquivos privados do app separados das tabelas; no banco, ID, dono, tipo, tamanho,
digest padrão de integridade, versão e estado. Não guardar caminhos absolutos ou
URIs temporárias como identidade portável. Copiar conteúdo autorizado para área
privada e usar arquivo temporário/rename com recuperação de operações interrompidas.

SQLite e filesystem não têm commit conjunto: prever estados pendente/disponível,
verificação de existência/integridade e limpeza conservadora de órfãos. Não marcar
anexo como sincronizado antes da confirmação do conteúdo e dos metadados. Retenção
e exclusão dependem das referências e dos dispositivos ativos, sem coleta prematura.

O backup JSON atual não comporta anexos binários. Caso sejam implementados, propor
um pacote versionado com manifesto e arquivos, verificações e limites contra
extração fora da pasta e arquivos excessivos. Não embutir base64 no Ledger atual.

## 4. Contrato futuro de sincronização — requisitos, não implementação

1. Cada agregado tem revisão confirmada pelo servidor, revisão-base da edição e
   estado local. Timestamps continuam informativos. Revisão não é relógio do aparelho.
2. Escrita local e inclusão na outbox persistente acontecem na mesma transação.
   Operação possui ID estável, conjunto, agregado, revisão-base e payload versionado.
   Alterações novas não podem ser apagadas pelo ACK de uma operação anterior.
3. Servidor aceita revisão-base compatível e registra alteração, resultado idempotente
   e sequência incremental na mesma transação. Repetir o ID de operação retorna o
   resultado anterior; reutilizá-lo com outro payload é erro. Autorização continua
   obrigatória mesmo em repetições. Retenção da deduplicação precisa cobrir retries.
4. Pull usa cursor opaco/ordenado pelo servidor, paginação e limites. Aplicação de
   página e avanço do cursor são transacionais. Mudanças remotas não geram eco na
   outbox; registros com edições locais pendentes entram na política de conflitos.
5. Exclusões geram tombstones duráveis, distintos de arquivamento. Reter até haver
   confirmação dos dispositivos ativos ou aposentadoria explícita. Cliente com
   cursor expirado precisa de ressincronização controlada, não ausência presumida.
6. Conflitos preservam versão-base, local e remota. Edição/edição e edição/exclusão
   exigem resolução explícita; não adotar última escrita vence em eventos financeiros.
   Aceitar uma resolução cria nova operação com revisão-base atual.
7. API tem versão própria e DTOs próprios, separados de entidades Room/backup.
   Dependências entre cadastros e despesas são validadas transacionalmente. Não
   confirmar lote que deixa referências inválidas; definir limites e ordenação.
8. Primeiro pareamento define importar/adotar/reconciliar dados existentes. Restore
   de backup do servidor exige nova geração ou mecanismo de invalidação de cursores:
   um cursor anterior não pode ocultar perda de alterações após recuperação.

O core é Kotlin/JVM sem dependência Android e pode compartilhar dinheiro, unidades,
validações e cálculos com backend JVM. Separar formatação pt-BR, relógio/fuso implícitos
e validação de Ledger completo das futuras validações por agregado. Reutilização
não significa reaproveitar controles de interface como autorização: servidor valida
sempre identidade, acesso ao conjunto, referências e regras financeiras.

## 5. Segurança e configuração futura

Pareamento autorizado individual por dispositivo, identidade própria e revogação
no servidor. Credenciais locais protegidas com mecanismos estabelecidos apoiados
no Android Keystore, sem exportação em backups. Keystore protege material de chave;
não se presume que um token textual seja armazenado diretamente como uma chave.
Definir expiração, renovação e recuperação antes da implementação da autenticação.

HTTPS com cadeia e identidade do servidor validadas, inclusive na rede local.
Definir provisionamento explícito de confiança se houver CA privada; nunca trust-all,
hostname verifier permissivo ou fallback HTTP. Endereço, confiança e credenciais
são configuração externa, sem endpoints privados embutidos no código/APK público.
Não depende de VPN nem exige acesso externo. A permissão INTERNET só será avaliada
na futura etapa de rede. Sem telemetria, terceiros ou criptografia própria.

O modo sem servidor deve continuar completo. Build offline é possível com toolchain
e dependências previamente disponíveis; o primeiro download dessas dependências não
é dispensado. Logs operacionais futuros não incluem payloads financeiros ou segredos.

## 6. Plano de migração a apresentar e aprovar antes da execução

1. Fixar contratos e fixtures sintéticas para bancos físicos 1 contendo documentos
   lógicos 1–4. Inventariar todos os campos, inclusive legados e preferências.
2. Projetar schema relacional, índices, FKs, conversores e mapeamento campo a campo.
   Propor migração manual Room 1 → 2, sem ainda alterar a declaração @Database.
3. Em migração transacional, ler/validar documento antigo, criar tabelas e inserir
   catálogos antes dos dependentes. Preservar IDs e valores; falhar integralmente
   diante de inconsistência. Não corrigir dados pessoais por inferência.
4. Comparar contagens por entidade, IDs, centavos por evento/moeda, totais, itens,
   relações, filtros, lembretes, preferências e metadados de importação. Rodar
   foreign_key_check e validações de domínio. Só concluir migração se tudo conferir.
5. Manter documento legado como recuperação imutável temporária, sem duas fontes
   de escrita. Ele não é fallback automático após novas gravações relacionais,
   pois isso descartaria alterações. Remoção futura tem política explícita.
6. Testar reabertura e atualização sobre banco preenchido. Falha preserva banco;
   não permitir fallback destrutivo ou exigir reinstalação. Downgrade do APK não
   é garantido por preservar a assinatura; documentar compatibilidade e recuperação.
7. Entregar primeiro somente persistência normalizada offline. Metadados de sync,
   outbox e protocolo entram em etapas aprovadas posteriores. Não gerar uma fila
   de todo o histórico sem decisão explícita de inicialização do conjunto.

### Testes necessários para autorizar a migração

- MigrationTestHelper/schema exportado, físico 1 → novo schema, documentos 1–4;
  IDs não UUID, catálogos arquivados, setores múltiplos, campos legados e ausência
  de pagamento preservados; nenhum dado real.
- Falhas durante inserção, validação, escrita de recuperação e commit; disco cheio,
  documento corrompido, limite de tamanho e reinício após interrupção. Preservar
  banco original, sem recuperação silenciosa que suprima dados novos.
- Igualdade financeira, relatórios e intervalos de consumo antes/depois, BigDecimal,
  soma dos procedimentos sem dupla contagem, importação CSV/JSON e backup roundtrip.
- Escritas concorrentes, integridade das FKs, referências a arquivados, restauração
  transacional, snapshot de exportação e desempenho com histórico sintético grande.
- Em etapa posterior: dois clientes offline, ACK perdido/repetido, conflito,
  edição/exclusão, retomada de cursor, revogação, restore e expiração de tombstones.
- Anexos somente depois: interrupção entre arquivo/banco, integridade, órfãos,
  ausência de arquivo e recuperação do pacote.

Testes existentes de LedgerStore cobrem reabertura, rollback de modificação inválida,
restauração/recuperação, recusa de estado corrompido e evolução de documento lógico.
Eles não comprovam migração física relacional, concorrência distribuída ou falhas
entre filesystem e SQLite. Esta auditoria não declara esses cenários validados.

### Verificação desta auditoria

Na branch `dev/storage-audit`, executado offline com JDK 17:

```sh
./android/gradlew -p android :core:cleanTest :app:cleanTestDebugUnitTest :core:test :app:testDebugUnitTest --offline --no-daemon
```

Resultado: BUILD SUCCESSFUL; 72 testes core e 42 Android/Robolectric, zero falhas,
erros ou testes ignorados. As tarefas de teste foram executadas novamente após
limpar seus resultados anteriores. `git diff --check` passou. Confirmado ignore
dos JSONs em References e configuração de assinatura; nenhum arquivo rastreado
em References/references/private/backups/exports/attachments. Não houve teste em
aparelho físico, lint ou geração de APK nesta etapa de documentação.

## 7. Referências técnicas

- [Room: migrações manuais e testes](https://developer.android.com/training/data-storage/room/migrating-db-versions).
- [Android Keystore](https://developer.android.com/privacy-and-security/keystore).
- [Configuração de segurança de rede e confiança](https://developer.android.com/privacy-and-security/security-config).

Nenhum arquivo pessoal foi necessário para esta auditoria: análise baseada em código,
schemas versionados, documentação e testes sintéticos. References permanece ignorada.
