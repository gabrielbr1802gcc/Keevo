# Keevo 0.4.0-rc.5

Pré-release preparada sobre `dev/attachment-storage-recovery` em `064b8fc`,
descendente da RC.4 (`8413b74`). O APK oficial mantém `app.keevo`, a assinatura
anterior e as mesmas permissões. O versionCode passa de 10 para 11. A variante
Dev continua independente em `app.keevo.dev`.

A [gestão de anexos e recuperação](anexos-locais.md) descreve a prioridade das
transferências, a verificação das cópias e o perfil de conexão voluntário.
Room 7, SQLite 3, JSON 4 com leitores 1–4, ZIP 1, protocolo financeiro v1 e
`attachments-v1` permanecem inalterados. A distribuição inclui a CLI com
`replace-device`. O servidor `63a1201` continua compatível.

### Atualização e validação física

No emulador Android 15, o APK da RC.4 baixado do GitHub recebeu um ZIP
sintético com dois lançamentos e três anexos. A instalação da RC.5 por
sobreposição preservou o UID, a data de primeira instalação, os dados das
36 tabelas e os hashes dos três originais. O app reabriu e as verificações
de integridade e chaves estrangeiras do SQLite passaram.

O responsável pelo projeto confirmou em aparelhos físicos as transferências
prioritárias, o progresso, a correção da oscilação dos ícones, o cache, as
cópias offline, a limpeza, a proteção das pendências e a exportação do perfil.

### Pendências futuras

- Atualizar a ferramenta administrativa `keevoctl` no Debian.
- Implementar os filtros `devices --active` e `devices --revoked`.
- Validar em aparelho físico a importação do perfil após reinstalação.
- Validar operacionalmente `replace-device` no Debian.

### Verificações locais

- 238 testes distintos passaram com dados sintéticos. Foram 77 no core,
  129 no Android (incluindo Robolectric), 19 no servidor e 13 nas ferramentas
  Python. A cobertura inclui o compartilhamento de uma transferência em curso,
  cancelamento, retomada após reabrir o Room, perda de leitura durante o
  download, restauração portátil, rejeição de originais ausentes, limpeza
  conservadora, mudança de credenciais e rollback da substituição.
- Um ensaio isolado usou o módulo de persistência do servidor `63a1201`
  para aceitar o convite gerado pela CLI atual e ler o conjunto. A credencial
  antiga foi revogada e a repetição do convite, recusada. SQLite permaneceu
  na versão 3, com verificações de integridade e chaves estrangeiras válidas.
- Com JDK 17 e Gradle offline, foram executados `:core:test`,
  `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:lintRelease`,
  `:app:assembleDebug` e `:app:assembleRelease`. Lint sem erros e com oito
  avisos em cada variante. No servidor, `test :core:test installDist distZip`.
  As ferramentas foram verificadas com `python3 -m unittest discover -s server/tools`.

# Estado — Keevo 0.4.0-rc.4

A RC.4 usa versionCode 10 com `app.keevo` e mantém `app.keevo.dev`.
Os formulários mantêm o check no topo. A seção **Mais opções** aparece uma
vez por rascunho, abre na própria tela e contém observações e anexos. O
desconto histórico é preservado e permanece disponível aos importadores,
aos formatos de backup e à sincronização.

O rascunho mantém metadados no estado salvo do formulário e originais no
cache privado. A confirmação escreve o lançamento, a outbox financeira e as
referências de anexos na mesma transação Room. Cancelar limpa os arquivos
temporários do formulário. As filas de envio continuam independentes e
processam somente registros confirmados. Consulte o [guia de atualização e
recuperação](integracao-cas.md).

### Validação da RC.4

- Passaram 77 testes de core, 118 Android/Robolectric, 17 de backend e
  13 Python. Lint de Dev e Official terminou com nove avisos em cada
  variante e zero erros. Os dois APKs e a distribuição do backend
  compilaram com JDK 17.
- No emulador Android 15, o APK oficial atualizou a RC.3 com o mesmo
  certificado, diretório e primeira instalação. A migração Room 5 → 7
  preservou os dados existentes, o desconto, a sessão pareada, a
  credencial cifrada, o cursor, as permissões RCUD e a outbox. As
  verificações de integridade e chaves estrangeiras passaram.
- O seletor nativo e a câmera virtual adicionaram PDF, PNG e JPEG sem
  perder os campos digitados. O ensaio verificou remoção, descarte,
  salvamento offline e exportação ZIP com centavos, desconto e hashes
  dos três originais. Após reconectar, o WorkManager drenou as filas no
  próximo ciclo e sincronizou os originais com o backend `63a1201`
  executado localmente, via HTTPS com uma CA sintética.
- O responsável pelo Keevo confirmou em aparelhos físicos na RC.4 a
  atualização com histórico, formulários, criação com anexos, câmera,
  sincronização bidirecional, deduplicação CAS, visualização offline,
  permissões RCUD e restauração do ZIP após desinstalação e reinstalação.
  Esse relato se refere à versão pública anterior às mudanças locais.

## Histórico — integração local CAS

A branch `dev/cas-integration` parte de `664c474` e incorpora a linha de
anexos e backup portátil com os commits originais. A interface de
sincronização conserva o diagnóstico opcional da RC.3, a rolagem própria
da tela e o agendamento manual sem o indicador geral de carregamento.
A opção de baixar anexos pelo Wi-Fi fica abaixo dos controles da tela.

Room usa o schema 7 e o servidor usa SQLite 3. A API financeira continua
na versão 1. Consulte o [guia de atualização e validação](integracao-cas.md).

## Histórico — branch `dev/full-archive`

Base `dc09e69`. O backup completo ZIP valida o manifesto v1, o JSON
financeiro, os caminhos, a deduplicação, os tamanhos e os hashes antes
da prévia. A confirmação substitui o Ledger e os vínculos dos anexos
em uma transação Room. O JSON tradicional continua disponível e preserva
os anexos já existentes no aparelho.

Room 7 acrescenta o snapshot de referências de recuperação. A migração
mantém os formatos financeiros e o armazenamento CAS existentes. A
instalação offline recupera arquivos e histórico sem credenciais ou
servidor. Arquivos grandes usam streaming e espaço temporário privado.
O backend, o protocolo financeiro, a publicação e a instalação em
produção permanecem na revisão anterior.

Os 210 testes passaram com dados sintéticos, sendo 77 do core, 110 do
Android, 15 do backend e oito das ferramentas. Foram verificados ZIP de
aproximadamente 48 MiB, deduplicação, caminhos inválidos, objetos ausentes,
arquivos corrompidos e interrupção da restauração com rollback. A validação
usou JVM, Robolectric e arquivos locais. Não houve ensaio em aparelho físico.
As builds debug e release e a distribuição local do backend passaram.
O lint ficou sem erros, com nove avisos preexistentes. A inspeção dos APKs
confirmou as permissões da RC pública e não encontrou fixtures, segredos
ou novos endpoints privados.

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
./android/gradlew -p server test :core:test installDist --offline --no-daemon
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:lintVitalRelease :app:assembleDebug :app:assembleRelease --offline --no-daemon
```

[Formato, limites e recuperação](backup-completo.md)

### Revisão local da tarefa 02-portable-archive

A revisão sobre `26be2ea` preservou o manifesto v1, o JSON financeiro 1–4,
o SHA-256 padrão e a transação Room 7. A área privada de preparo agora é
liberada no primeiro uso de backup completo após o reinício do processo.
A interface informa o requisito de desvinculação antes da restauração e
mantém o aviso de privacidade para as duas opções de exportação.

Passaram 84 testes sintéticos de JVM, sendo 77 do core e sete do ZIP portátil,
com `K2JVMCompiler` 2.1.20 e `JUnitCore` 4.13.2 executados diretamente no JDK 17.
Também passaram os oito testes de `PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v`.
Em uma cópia só com arquivos rastreados, `gradle -p server :core:test test --offline --no-daemon --max-workers=2`
parou ao abrir o socket local do processo Gradle. A validação complementar
em namespace isolado com loopback passou com 77 testes de core, 112 Android
e 15 do servidor, incluindo os testes de preparo e restauração. Lint, build
Dev e installDist também passaram nos mesmos insumos de código.

### Auditoria local 03-cas-audit

A auditoria conferiu a autorização por conjunto, dispositivo e referência,
a instalação do objeto antes da confirmação no SQLite e a transação Room
que restaura o Ledger com seus vínculos. Anexos de lançamentos ausentes do
estado ativo ficam ocultos até a recuperação. O CAS limita a leitura ao
tamanho anunciado mais um byte, restringe as permissões dos temporários e
substitui atomicamente cópias locais corrompidas após verificar o original.
As verificações de cancelamento ocorrem também durante a leitura e antes
da publicação dos vínculos.

Backups gerenciados do schema 3 exigem manifesto inclusive para um CAS
vazio. A ferramenta limita a leitura do manifesto, verifica cursores e
vínculos e remove os auxiliares criados pela tentativa quando uma publicação
falha. A retenção preserva objetos. Um encerramento abrupto ainda pode
deixar temporários ou objetos íntegros sem referência. A recuperação gera
uma cópia separada e continua exigindo a reconciliação descrita no runbook.

Passaram 12 testes da ferramenta Python e 102 testes diretos de JVM
(77 do core, oito do ZIP e 17 do servidor), todos com dados sintéticos.
A execução JVM usou `K2JVMCompiler` 2.1.20 e `JUnitCore` 4.13.2 com JDK 17
e dependências em cache. As primeiras invocações do Gradle 8.11.1 falharam ao
abrir o socket local do processo de build. A execução complementar em
namespace isolado com loopback passou com 77 testes de core, 114 Android e
17 do servidor, incluindo visibilidade de anexos e recuperação no Room.
Lint, build Dev e installDist também passaram.

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
gradle -p server :core:test test --offline --no-daemon --max-workers=2
gradle -p android :core:test :app:testDebugUnitTest --offline --no-daemon --max-workers=2
```

### Validação local 04-compatibility

As classes de migração foram executadas em SQLite JDBC 3.51.3.0 com um
adaptador temporário para a interface de banco do Android. Cada passo de
Room 1 a 7 foi comparado com o schema versionado de destino, incluindo
colunas, índices e chaves estrangeiras. Também foram exercitadas atualizações
até 7 a partir de bancos preenchidos criados com os schemas físicos 2 a 6.
As verificações de integridade e de chaves estrangeiras passaram. As
atualizações preservaram as linhas dos snapshots financeiros, cursores,
permissões, bytes pendentes, tombstones e referências de anexos presentes
em cada versão.

A fixture histórica `keevo-v1.json` e os documentos sintéticos dos formatos
2 a 4 preservaram os IDs, as moedas e os centavos de cada lançamento após a
migração e na leitura do JSON reexportado. Os filtros por período e espaço,
os agrupamentos financeiros, a distribuição por procedimento e os
intervalos de consumo produziram resultados iguais antes e depois.

Passaram 77 testes do core, oito do ZIP e 17 do servidor por execução direta
com `K2JVMCompiler` 2.1.20 e `JUnitCore` 4.13.2 no JDK 17. Os testes do
servidor cobriram as migrações SQLite 1 → 2 → 3, a API financeira v1,
repetições idempotentes, revisões e exclusões. Passaram também os 12 testes
Python de backup. Nenhuma regressão foi identificada nessas verificações.

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
gradle -p android :core:test :app:testDebugUnitTest --offline --no-daemon --max-workers=2
gradle -p server :core:test test --offline --no-daemon --max-workers=2
```

As primeiras suítes Gradle pararam antes dos testes ao abrir o socket local
do processo de build (`Operation not permitted`). A validação complementar em
namespace com loopback, Gradle 8.11.1 e JDK 17 passou com 77 testes de core,
114 Android e 17 do servidor, além de lint, build Dev e installDist. Os
ensaios JDBC verificaram o SQL das migrações e os testes Robolectric
exercitaram o Room e o caminho de restauração. A instalação e a atualização
da versão com arquivos portáteis ficam pendentes em aparelho ou emulador.

### Benchmark local 05-benchmark-100k

Um aquecimento e três repetições verificaram a exportação, abertura,
consultas e recuperação SQLite/CAS com exatamente 100.000 lançamentos
sintéticos. Em `tmpfs`, exportar teve mediana de 171,812 ms e preparar um
candidato isolado teve mediana de 251,840 ms. Todas as rodadas preservaram
os lançamentos, os centavos e as referências. O perfil, os comandos e os
limites estão no [relatório do benchmark](benchmark-100k.md).

### Auditoria local 06-performance

O utilitário SQLite/CAS verifica a cópia temporária antes de publicar um
objeto novo e verifica o destino quando reutiliza um objeto. No perfil de
100.000 lançamentos com 80 MiB em originais sintéticos, a mediana de exportação
caiu de 296,200 para 242,661 ms e a de preparação do candidato isolado caiu de
423,805 para 314,166 ms. Os 13 testes Python passaram. O perfil menor, as
verificações de integridade, o espaço necessário e a revisão por leitura de
código do caminho Android offline estão no [relatório](benchmark-100k.md#performance-comparison).

### Documentação técnica local 07-technical-docs

Os 13 testes Python passaram e os dois perfis sintéticos de 100.000
lançamentos preservaram os centavos e os vínculos. A documentação distingue
o ZIP portátil da recuperação no servidor e registra a execução com os
perfis de 1 MiB e 80 MiB. [Guia técnico](backup-completo.md) ·
[Medições e reprodução](benchmark-100k.md#observed-results)

## Histórico — branch `dev/attachments-cas`

Base `db2ebb9`. Room 6 mantém metadados e cursor de anexos em tabelas
separadas dos lançamentos. A extensão `attachments-v1` do servidor usa
SQLite 3 para as referências e um CAS privado para os originais. O cliente
financeiro v1 continua compatível. O backend anterior requer seu schema
correspondente para rollback.

O clipe fica no editor de lançamentos salvos. Arquivos existentes e captura
usam seletores nativos, sem novas permissões de câmera ou armazenamento.
Os arquivos podem ser abertos offline e o download pode ser solicitado por
anexo ou ativado para a rede Wi-Fi selecionada. A fila permanece disponível
em servidor legado e após falhas de transferência. Referências são
vinculadas ao conjunto para evitar reenvio automático a outro servidor.

Na recuperação, o utilitário valida o snapshot SQLite, seu manifesto e
os objetos referenciados. Gerações de backup compartilham objetos imutáveis
e não acionam coleta destrutiva. A exportação completa com anexos está
projetada. O importador e exportador JSON financeiro continuam compatíveis.

O módulo inicial reinicia transferências interrompidas desde o começo.
Limites de disco, ativação no Debian e validação da câmera e do visualizador
em aparelho físico ainda dependem do ambiente de destino. Testes desta
branch usam somente dados sintéticos. Produção, releases e `main` ficam
fora do escopo desta entrega.

Passaram 77 testes do core, 99 do Android, 15 do backend e oito das
ferramentas de backup. Os casos incluem duplicação, limite de 20 MiB,
hash inválido, interrupção, autorização antes da confirmação,
incompatibilidade de schema, reabertura, rede HTTPS em loopback e cópia
isolada com objetos corrompidos recusados.

As builds Android debug e release e a distribuição do backend passaram.
O lint ficou sem erros, com nove avisos, incluindo uma sugestão de KTX para
preferências de download. Os APKs mantêm as permissões da RC pública. A
inspeção local não encontrou fixtures, segredos ou novos endpoints privados.

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
./android/gradlew -p server test :core:test installDist --offline --no-daemon
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:lintVitalRelease :app:assembleDebug :app:assembleRelease --offline --no-daemon
```

[Contrato CAS e exportação futura](anexos-cas.md) · [Runbook de recuperação](recuperacao-sync.md)

## Histórico — Keevo 0.4.0-rc.3

Base funcional `db2ebb9`. O Android grava no Room 5 o último ciclo concluído, a
categoria da última falha e a página necessária à comparação por lançamento.
O protocolo v1, o schema do backend e o formato de backup financeiro não mudam.
A contagem de pendências vem da outbox. A migração conserva revisões,
credenciais e envios preparados. A primeira sincronização concluída após
a migração preenche a data do diagnóstico.

O Journal recebe decisões por lançamento sobre a revisão recebida, valida a
página inteira em transação e mantém pendências independentes. A comparação
usa a última permissão recebida. O backend revalida a permissão e a revisão de
cada envio. Não há mesclagem automática por campo. Lotes com cadastros em
conflito e escolhas com vínculos incompatíveis exigem revisão ou a opção de
recuperação integral. Versões anteriores do Android não abrem Room 5.

A distribuição do servidor inclui o utilitário Python para snapshots
consistentes, integridade, retenção e ensaio. A recuperação produz uma cópia
isolada com identidade nova e credenciais antigas revogadas. Troca do banco
ativo e reconciliação são ações do operador. Testes e ensaios desta branch usam
somente dados sintéticos.

O mantenedor confirmou em aparelho físico a migração Room 4 → 5, a escolha
das versões local e remota e a preservação de lançamentos independentes.

O painel de diagnóstico abre pelo menu de três pontos em **Ajustes →
Sincronização privada**, abaixo dos controles. Sua preferência é local e começa
desativada. A leitura de estado e o agendamento manual ficam fora do indicador
geral de operação. A tela tem rolagem própria, independente da lista de Ajustes.
Em um ciclo manual no emulador com TLS local e dados sintéticos, os botões de
sincronizar e desvincular mantiveram a posição antes, durante e depois da
requisição. O diálogo de comparação mantém as datas ISO 8601, a revisão recebida
e as escolhas explícitas.

Passaram 77 testes do core, 96 do Android, 10 do servidor e seis da ferramenta
de manutenção. A cobertura inclui migrações interrompidas com rollback,
conflitos simultâneos, permissões alteradas, revisões de posição, falhas de
integridade, preservação do journal, diagnóstico opcional e reabertura da tela.

A variante Keevo Dev usa `app.keevo.dev`. A versão oficial usa `app.keevo`,
versionCode 9 e a assinatura da RC.2.

Os builds Dev, release e servidor passaram. Lint registrou zero erros e oito
avisos preexistentes. No emulador Android 15, o APK oficial atualizou a RC.2
via `adb install -r` e abriu offline. As verificações do SQLite aprovaram a
migração Room 4 → 5 com a mesma instalação, conteúdo financeiro e outbox
sintéticos. A auditoria conferiu o histórico enviado, a assinatura, o manifesto
e os arquivos dos APKs.

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
./android/gradlew -p server test :core:test installDist --offline --no-daemon
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:lintVitalRelease :app:assembleDebug :app:assembleRelease --offline --no-daemon
```

[Runbook de recuperação](recuperacao-sync.md) ·
[Diagnóstico e comparação](sincronizacao-privada.md#diagnóstico-e-comparação)

## Histórico — Keevo 0.4.0-rc.2

Base funcional `79cc68d`. A pré-release mantém `app.keevo` e o certificado da
RC.1, com versionCode 8. A migração Room 3 → 4 guarda a última política
recebida. O servidor migra SQLite 1 → 2 para registrar permissões por
dispositivo. A API v1, as credenciais existentes e o formato dos backups
financeiros continuam compatíveis. APKs antigos não abrem o Room 4.

O mantenedor relatou validação física das migrações, retrocompatibilidade,
sincronização ao salvar e abrir, permissões `r`, `rc`, `rcu`, `rcud` e bloqueio
integral, alterações de permissões offline e recuperação de pendências.

## Auditoria da entrega

| Área | Cobertura de validação local |
| --- | --- |
| Agendamento | WorkManager verifica que eventos em sequência convergem em um trabalho pendente, além do periódico de 15 minutos, e que um aparelho sem pareamento não agenda trabalho. O teste de gravação verifica o gatilho após o commit e que preferências locais não agendam sync. |
| Autorização | O servidor valida a transação inteira, combina permissões de leitura e escrita, limita convites e não recebe comandos administrativos pela API. A corrida de revogação verifica que um push pode concluir antes da revogação e que pedidos seguintes ficam bloqueados. |
| Dados e rede | Testes sintéticos cobrem migrações, edição contra exclusão, duas gravações na mesma revisão, reenvio idempotente, resposta perdida no push, pull interrompido e lote recusado seguido de nova autorização. Os testes de TLS usam certificados temporários em loopback. |
| Recursos | O servidor limita pareamento a 4 KiB, push a 8 MiB, lote a 20 mil mutações e agregado a 256 KiB. O Android recebe uma página por vez e usa backoff quando esgota o orçamento da execução. O servidor ainda valida o estado completo ao aplicar um lote e retém tombstones e recibos. A implantação permanece dimensionada para rede privada e conjuntos pequenos. |
| Privacidade | A inspeção local verifica caminhos rastreados, pontos de log da API, manifesto e conteúdo dos APKs. O CLI mostra convites apenas sob comando explícito do operador. Referências privadas e dados financeiros reais ficam fora desta validação. |

A remoção de uma permissão interrompe futuras operações daquela credencial.
Dados já baixados continuam disponíveis localmente. O Android precisa de leitura
para manter revisões e confirmar seus próprios envios. Temporização, consumo de
bateria e execução em segundo plano dependem do Android e ainda precisam de
medição em aparelhos. A preparação desta release utilizou ambientes isolados.

Todas as suítes passaram com 77 testes do core, 89 do Android e 9 do servidor.
`lintDebug` registrou oito avisos preexistentes e zero erros.
`lintVitalRelease`, `assembleRelease` e `installDist` passaram. A inspeção do
APK oficial conferiu o identificador, as permissões do manifesto e a assinatura
em relação à RC.1. A auditoria verificou os commits enviados e o conteúdo do APK.

No emulador Android 15 em modo avião, a v0.3.3 com dados sintéticos foi
atualizada para a RC.1 e depois para a RC.2 com `adb install -r`. A RC.2
abriu o histórico e manteve a mesma instalação, IDs, valores em centavos e
outbox na migração Room 3 → 4. O SQLite aprovou as verificações de integridade
e chaves estrangeiras.

```sh
./android/gradlew -p server test :core:test installDist --offline --no-daemon
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:lintVitalRelease :app:assembleRelease --offline --no-daemon
```

[Contrato e limites](sincronizacao-privada.md) · [Proposta de anexos](anexos-cas.md)

## Histórico — Keevo 0.4.0-rc.1

A pré-release usa `app.keevo`, versionCode 7 e o certificado de assinatura
da v0.3.3. Keevo Dev mantém `app.keevo.dev` e armazenamento independente.
A sincronização continua opcional e usa o protocolo v1.

## Validação da pré-release

- Core Kotlin com 77 testes, Android/Robolectric com 83 e servidor com 4.
  Todos passaram, incluindo migrações, restauração, sincronização e TLS.
  `lintDebug` passou com oito avisos e zero erros. `lintVitalRelease` e
  `assembleRelease` passaram.
- No emulador Android 15, instalamos o APK publicado da v0.3.3 e
  preenchemos o Room 1 com dados sintéticos. Instalamos a RC por cima com
  `adb install -r`. A mesma instalação abriu offline com Room 3. Foram
  preservados três lançamentos, 50.322 centavos, IDs, vínculos, procedimentos,
  metadados de importação, lembrete, relatório salvo e preferências.
  `integrity_check` e `foreign_key_check` passaram e a sessão de sync ficou vazia.
- Os comandos foram `./android/gradlew -p android :core:test :app:testDebugUnitTest
  --offline --no-daemon`, `./android/gradlew -p android :app:lintDebug
  :app:lintVitalRelease :app:assembleRelease --offline --no-daemon` e
  `./android/gradlew -p server test :core:test --offline --no-daemon`.
- O mantenedor confirmou importação da CA, pareamento e primeira publicação no
  servidor privado com Keevo Dev em aparelho físico. A sobreposição desta RC foi
  testada no emulador. A validação da RC usou somente dados sintéticos.

O servidor já implantado pode continuar usando a API v1. Consulte o
[guia Debian 13](../server/README.md) e o [guia de CA privada](tls-ca-privada.md).
Exporte um backup JSON antes de atualizar. A v0.3.3 não abre o banco migrado,
e o backup Keevo continua no schema lógico 4 com leitura dos schemas 1–4.

## Histórico — desenvolvimento da sincronização

| Componente | Estado verificado |
| --- | --- |
| Room 2 | Base preservada no commit local `4323d2c`. Migração física 1 → 2, IDs, integridade financeira, recuperação e JSON 1–4 validados por testes sintéticos. |
| Contrato v1 | Implementado no core. Revisões por agregado, recibo idempotente, tombstones, cursor de lotes, proteção de bootstrap e estado local separado. |
| Backend Ktor/SQLite | Build local e quatro testes aprovados. Pareamento, autenticação, revogação, concorrência e rollback verificados. TLS real em loopback aprovou certificado confiável e recusou CA desconhecida, nome diferente e HTTP. |
| Android | Implementado com Room 3, outbox transacional, WorkManager e credenciais protegidas. Seis testes novos de integração local verificam migração, reconexão, edição durante envio, conflito, rollback e lotes grandes. |
| Debian e dispositivos | Template systemd e instruções disponíveis. Configuração real de TLS/firewall, instalação e teste de dois dispositivos em LAN ou VPN permanecem pendentes. |

As suítes passaram com 77 testes de core, 79 Android/Robolectric e 4 do servidor.
A verificação Android de armazenamento usa bancos sintéticos. Keystore, roteamento
Wi-Fi/VPN, permissões de rede e execução periódica em aparelho físico ainda precisam
ser verificados no ambiente de destino. O teste de TLS usou um processo real do
backend e um certificado sintético em loopback. [Contrato e limites](sincronizacao-privada.md)

A implementação está na branch local `dev/private-sync`, derivada da branch
`dev/room-2-normalization`. A publicação 0.3.3 permanece em `c777f4c`.

## Histórico — desenvolvimento relacional após 0.3.3

A release pública 0.3.3 permanece inalterada. Esta branch implementa Room físico 2,
migração não destrutiva 1→2, escrita diferencial e recuperação relacional atômica.
Plano, tabelas, limites e compatibilidade em [normalizacao-room-2.md](normalizacao-room-2.md).
Versão do app 0.3.3/code 6 e backup lógico 4 não foram incrementados. Sem release,
backend, sincronização ou novas permissões. A seção abaixo registra a entrega
anterior como histórico; resultados desta etapa ficam ao final.


## Auditoria de armazenamento

A proposta em [auditoria de armazenamento](auditoria-armazenamento.md) permanece
como referência. Não foi executada migração relacional ou implementada sincronização
nesta release; os resultados daquela auditoria estão registrados no documento.

## Entrega

A entrega 0.3.3/code 6 incorpora a preview pós-0.3.2 e os refinamentos abaixo. A publicação oficial foi autorizada após testes e revisão de privacidade; os assets de 0.3.2 são preservados.

- Contexto Carro com veículo ativo persistente, card superior compacto, seletor e isolamento de histórico, relatórios, formulários e lembretes. Seleção explícita de múltiplos veículos continua disponível nos filtros.
- Configurações agrupadas em subpáginas. Cadastro e edição de veículos e motoristas exclusivamente nessa área; formulários e importadores apenas selecionam cadastros existentes ou encaminham ao gerenciamento, mantendo o fluxo aberto.
- Veículos com identificação, características técnicas, documentação opcional, dados financeiros e observações em seções recolhidas. Migrações não inferem marca, modelo, ano ou tipo. Arquivamento preserva vínculos históricos.
- Catálogos editáveis de motoristas, combustíveis, estabelecimentos e procedimentos; motivos antigos permanecem somente para compatibilidade. Filiais não são unificadas apenas pelo nome. Unidades incompatíveis não participam dos mesmos cálculos.
- Histórico automotivo mensal compacto com timeline, detalhes expansíveis, lembretes e indicadores compartilhados com os relatórios. Dados desconhecidos são omitidos; médias usam intervalos elegíveis entre tanques completos, incluindo parciais intermediários.
- Abastecimento com último hodômetro conhecido, combustível, cálculo decimal dos três campos, seleção inequívoca de tanque completo/parcial, posto acessível e opções secundárias recolhidas. Nenhuma pergunta sobre pneus foi adicionada.
- Serviços com múltiplos procedimentos e valores individuais dentro de um único evento financeiro. Relatórios por procedimento distribuem o mesmo total, sem dupla contagem.
- Hub original preservado com transição breve de fade, escala e deslocamento, respeitando animações desativadas.
- Importação local de JSON Drivvo, separada ou conjunta, com mapeamento de veículos existentes, prévia, confirmação, limitações explícitas, identidade de origem e reimportação idempotente. CSV preservado, com candidatos conservadores a duplicidade entre formatos e inclusão dependente de escolha explícita.

## Persistência e arquitetura

Backup lógico schema 4, com leitura dos schemas 1, 2 e 3. Room permanece no schema físico 1: o documento Ledger é validado e gravado em transação. IDs, registros antigos, preferências, filtros e lembretes são preservados, sem migração destrutiva. Valores monetários usam unidades mínimas inteiras e conversões BigDecimal.

O importador externo está no core, independente dos componentes Compose. Alterações posteriores na origem geram conflito, sem sobrescrever edições locais. Metadados de origem distinguem volume fornecido de volume derivado. Datas históricas são preservadas; horário ausente não é apresentado como conhecido. Falha de agendamento de avisos não impede a conclusão de um lançamento já salvo.

Refinamento de UX: tipos fixos após o hub; check Salvar no header, sem botão inferior; proteção contra descarte e envio repetido; Switch booleano de tanque cheio com parcial como estado inicial; posto pesquisável e motorista/pagamento na mesma linha; uma única seção Mais opções. O card do veículo mostra marca e dados conhecidos com símbolo genérico local, abrindo diretamente a página centralizada Veículos. Configurações tem header próprio, sem controles de histórico. A lupa abre busca temporária tolerante a acentos, intersectando filtros/contexto/veículo e reutilizando a timeline.

Arquivos desta rodada: `EntryContext.kt`, `ReportPeriod.kt`, `MerchantPicker.kt`, `ExpenseEditor.kt`, `AutomotiveEditors.kt`, `CompactPickers.kt`, `HistoryReports.kt`, `DrivvoImportScreen.kt`, `Model.kt` e `KeevoViewModel.kt`.

Arquivos principais: `HistorySearch.kt`, `CompactPickers.kt`, `AutomotiveModel.kt`, `Model.kt`, `VehicleTools.kt`, `Backup.kt`, `DrivvoJson.kt`, `DrivvoCsv.kt`, `KeevoViewModel.kt`, `AutomotiveEditors.kt`, `SettingsScreen.kt`, `VehicleHeader.kt`, `AutomotiveHistory.kt`, `ExpenseEditor.kt`, `DrivvoJsonImportScreen.kt` e `EntryHub.kt`.

## Verificação

114 testes aprovados: 72 de core e 42 Android/Robolectric, sem falhas. A suíte cobre preenchimento contextual, pagamento opcional, seleção/cadastro de locais, identidade de filiais, preservação de escolhas manuais, desconto histórico e períodos Mês/Ano/Total. A suíte inclui refinamentos de interface, busca, referência histórica de hodômetro, Switch completo/parcial, seleção de posto e proteção de salvamento/descarte. Lint aprovado com zero erros e 3 avisos; assembleRelease concluído. Assinatura do APK validada e comparada com a distribuição 0.3.0: mesmo certificado. Inclui migrações, backup, arquivamento, seleção persistente, isolamento de veículos, cálculos, múltiplos procedimentos, importações, deduplicação, integridade financeira, reabertura SQLite, navegação e formulários Compose. Fixtures versionadas são sintéticas. Revisão de interface por renderização Robolectric inclui tela estreita, fonte ampliada e temas claro/escuro.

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

Decisões/limites: cadastro antigo sem fuelIds precisa de configuração explícita para novos abastecimentos; não se inventam combustíveis por propulsão ou apelido. Campos históricos incompatíveis não são convertidos. Períodos personalizados continuam disponíveis nos filtros recolhidos e nos presets. Sem migração de schema, nova dependência, backend, permissão de internet ou alteração da assinatura. A entrega 0.3.2 mantém o pacote e a assinatura da versão anterior.

## Entrega pós-0.3.2

Novos campos opcionais: Merchant.sectors e Expense.description. MerchantCatalog restringe seletores por setor e separa a gestão em postos, frequência, setores e cadastros sem classificação. Associações são explícitas ou baseadas em tipo/uso histórico, sem inferir por nomes. Registros financeiros não são reclassificados em massa.

Captura de posição fica na linha do local; endereço/posição permanente ficam no cadastro. Posição de despesa é independente, inclusive de autofill posterior. Outras tem descrição direta, sem Mais opções; motivo sai da interface mantendo IDs antigos. Valor/pagamento compartilham linha responsiva fora do abastecimento. Gráficos mensais e proporções usam filtros existentes, com comparação automotiva por evento.

Arquivos centrais desta rodada: MerchantCatalog.kt, Model.kt, Backup.kt, EntryContext.kt, ExpenseEditor.kt, MerchantPicker.kt, AutomotiveEditors.kt, PositionCapture.kt, SettingsScreen.kt, CompactPickers.kt, HistoryReports.kt, MonthlyExpenseChart.kt e ReportCharts.kt, além dos testes e documentação.

Validação de localização usa um provedor simulado para concessão/recusa/indisponibilidade; não comprova diálogo de permissão nem sensor GPS reais. Renderizações locais cobrem Outras, fonte ampliada, seletor contextual e valores ocultos. Instalação/atualização em celular, sensores e notificações continuam pendentes. Novos backups schema 4 precisam desta implementação; APKs antigos não leem esse formato. Referências privadas continuam excluídas de código, APK e Git.

## Refinamentos 0.3.3

- Ajustes substitui a área principal, sem barra inferior, com um único Scaffold responsável pelos insets. Voltar retorna à aba anterior; estado das abas é preservado.
- Pagamento usa o formulário compartilhado em tela inteira com check Salvar. Seletor de cores HSV oferece paleta, sliders acessíveis, sugestões, prévia, confirmação/cancelamento e hexadecimal avançado. Cores anteriores permanecem exatas sem confirmação de mudança.
- Cadastro de locais não apresenta latitude/longitude editáveis. Preserva coordenadas anteriores e endereço; captura pontual continua opcional. Mapa adiado conforme [avaliação](mapas.md).
- Relatórios Carro/Despesas/Juntos possuem filtros próprios, sem escrever no histórico. Rosca por categorias reais, detalhes por toque, colunas empilhadas anuais de 12 meses e comparação anual no Total com até seis anos por página. Valores ocultos também ficam ausentes das descrições acessíveis.
- Room físico 1 e backup lógico 4 permanecem; leitores 1–4, importadores CSV/JSON, valores e IDs preservados. Nenhuma dependência ou permissão de rede foi adicionada.

Arquivos centrais: KeevoApp.kt, SettingsScreen.kt, PaymentColorPicker.kt, AutomotiveEditors.kt, HistoryReports.kt, MonthlyExpenseChart.kt, ReportFiltersSaver.kt e ReportCharts.kt; testes Ux033Test, SettingsNavigationTest e SpendingReportsTest.

### Validação da 0.3.3

126 testes aprovados: 76 core e 50 Android/Robolectric, zero falhas/erros/ignorados.
Comandos finais, offline com JDK 17 e dependências locais:

```sh
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:assembleRelease --offline --no-daemon
```

Lint: zero erros e cinco avisos (dependências, largura de tela, nome de modifier e
extensão KTX). Build release aprovado. Uma execução anterior combinada teve timeout
na prévia CSV assíncrona; o teste passou isoladamente e na suíte integral final,
executada separadamente de lint/empacotamento. O editor de pagamento inicialmente
não estabilizava a medição no diálogo; o formulário compartilhado com dimensões
definidas passou nos testes de seleção, cancelamento e persistência de cores.

Renderizações sintéticas revisadas: seletor de cores, Ajustes em tela estreita,
rosca/colunas em tema escuro e colunas com fonte 1,7 em tema claro. Permissões GPS
concedida/negada/indisponível são simuladas; instalação/atualização, teclado, sensores
e barras do sistema em dispositivo físico continuam como validação manual.

A revisão de privacidade verifica caminhos rastreados/staged e conteúdo do APK,
incluindo comparação local com identificadores/strings de referências privadas e
segredos de assinatura, sem publicar esses valores. Não houve importação dos
arquivos pessoais no banco de desenvolvimento.

APK conferido com apksigner/aapt: pacote app.keevo, versão 0.3.3/code 6, release não
depurável e mesmo certificado SHA-256 da distribuição oficial 0.3.2. Sem permissão
INTERNET, bancos, referências ou chaves no artefato. APK e checksum em releases/
(ignorado pelo Git), destinados exclusivamente aos assets da nova release.

## Validação do Room 2

150 testes aprovados (77 core e 73 Android/Robolectric), lint com zero erros e cinco
avisos preexistentes, e build debug concluído offline. Os testes usam bancos e
registros sintéticos. Atualização em aparelho físico permanece pendente. Confira os
comandos, os cenários de falha e os limites em [normalizacao-room-2.md](normalizacao-room-2.md).

## CA privada por servidor no Keevo Dev

A etapa sobre a base `6ae7541` acrescenta importação de CA X.509 com confirmação
SHA-256, confiança restrita à origem HTTPS e rotação verificada sem limpar cursor
ou outbox. O aplicativo de desenvolvimento usa `app.keevo.dev` com dados separados.
A validação local incluiu TLS real com certificados sintéticos, 77 testes core,
83 Android e 4 do backend, lint sem erros e APK debug conferido. Veja o [guia de
confiança TLS privada](tls-ca-privada.md). O teste em aparelho físico segue pendente.
