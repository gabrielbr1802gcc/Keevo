# Auditoria local da RC.3

**Tarefa 01-rc3-audit.** Na primeira tentativa, o Gradle falhou ao abrir um
socket TCP local antes de executar o lint e as tarefas Android. Passaram
77 testes do core, 10 do servidor, seis da ferramenta Python e um ensaio
sintético do SQL da migração Room 4 → 5.

## Origem e identidade

A tag local `v0.4.0-rc.3` referencia diretamente o commit de merge `664c474`.
Seus pais são `4c05929` (tag local `v0.4.0-rc.2`) e `45e3c83`, com
ancestral comum `79cc68d`. `db2ebb9` introduziu a migração Room 5, a
comparação de conflitos, o diagnóstico e a ferramenta de recuperação.
`45e3c83` tornou a exibição do diagnóstico opcional no aparelho e ajustou a
tela de sincronização. O merge consolidou a versão e os ajustes finais de
preferência e rolagem. A árvore inicial estava limpa em `664c474`.

| Item | Verificação na fonte da tag |
| --- | --- |
| Distribuição oficial | `app.keevo`, versão `0.4.0-rc.3`, versionCode `9`, acima do `8` da RC.2 |
| Variante Dev | `app.keevo.dev`, versão `0.4.0-rc.3-dev`, versionCode `9` |
| Compatibilidade | Room físico `5`, backup lógico `4` com a leitura de `1–4`, API de sincronização `v1` e schema SQLite do servidor `2` |

O diff RC.2 → RC.3 preserva os schemas Room exportados 1–4, o manifesto
principal e o código do servidor. O incremento do schema Android é aditivo.
O formato do backup mantém IDs e centavos. A mudança no envelope atualiza
o metadado `appVersion`.

## Migração e recuperação

- O builder do Room registra a cadeia de migrações até a versão 5. A última
  etapa acrescenta `lastSuccessAt` e `lastFailure` anuláveis à sessão e cria
  `sync_conflict_chunks`. O SQL preserva as tabelas financeiras, o cursor,
  as revisões, a política de permissões e os fragmentos pendentes.
- O ensaio executou os três comandos da migração extraídos de `SyncRows.kt`
  com Python e SQLite 3.51.2. Criou o schema 4 exportado e preencheu uma
  despesa de 12.345 centavos, sua categoria e seu pagamento, a sessão, uma
  revisão remota, uma entrada de outbox e dois fragmentos binários. Após
  rollback, a versão 4, os dados e o formato anterior da sessão foram
  preservados. Após aplicar o SQL, as colunas das 30 tabelas coincidiram
  com as do schema 5 recém-criado, os dados originais permaneceram iguais,
  o diagnóstico começou nulo e a tabela de conflitos vazia.
  `integrity_check` e `foreign_key_check` passaram. A abertura pelo Room
  e a execução dos seus callbacks dependem da suíte Android.
- O salvamento compartilhado marca a outbox na transação financeira.
  `SyncJournal` guarda UUID e payload dos envios em fragmentos e tenta o
  mesmo envio quando a resposta se perde. A aplicação do próprio lote
  no pull encerra o envio confirmado e preserva edições locais posteriores. Na
  resolução por despesa, as escolhas são validadas contra a página e as
  permissões atuais. Escolher a versão remota limpa a pendência daquele
  lançamento. Manter uma despesa excluída no servidor cria outro ID e
  exige permissão de criação. O teste Android que injeta uma interrupção
  em 4 → 5 confere rollback, reabertura e reenvio do lote preservado.
  [Journal](../android/app/src/main/java/app/keevo/sync/SyncJournal.kt) ·
  [Testes do journal](../android/app/src/test/java/app/keevo/sync/SyncJournalTest.kt)
- A recuperação integral reinicia a réplica e guarda o histórico ativo
  anterior no slot de recuperação ao concluir a adesão. O slot e o JSON
  financeiro cobrem o conteúdo ativo. Se houver exclusões pendentes,
  registre-as antes de limpar a fila. No servidor, o utilitário prepara
  um candidato em caminho novo, troca a identidade do conjunto, revoga
  aparelhos e remove convites. O runbook exige revisão do candidato antes
  da troca do banco ativo e reconciliação explícita das diferenças nos
  aparelhos. Os testes Python cobriram snapshot
  com WAL, rejeição de schemas incompatíveis, isolamento do candidato,
  falha sem publicação e retenção. [Runbook](recuperacao-sync.md)

## Privacidade e segurança operacional

- A triagem da tag abrangeu 132 caminhos rastreados. Foram analisados 131
  arquivos de texto por padrões de chaves e certificados PEM, tokens de
  serviços, atribuições literais, credenciais em URL e caminhos absolutos
  de contas locais. As marcações PEM pertenciam ao parser e às fixtures
  sintéticas. A atribuição sinalizada apontava para um arquivo externo no
  template systemd. O único binário rastreado era o JAR do wrapper Gradle.
  As 33 entradas passaram na verificação CRC e na triagem de nomes.
  A triagem por padrões cobre as classes de exposição listadas.
- Nenhum caminho rastreado da tag correspondeu a bancos, backups, APKs,
  chaves, configuração privada de assinatura ou pasta de referências.
  `git check-ignore --no-index --stdin` confirmou as regras para
  `References/`, `references/`, `private/`, bancos SQLite, arquivos
  de ambiente do servidor, extensões usuais de chaves e APKs. Caminhos
  sintéticos em `refs/` e certificados soltos `.crt`, `.cer` e `.der`
  ficaram fora das regras de exclusão testadas.
- O manifesto de origem exige a configuração que bloqueia cleartext e
  desativa backup Android. O TLS usa validação da cadeia de confiança e
  da identidade do host, com TLS 1.2/1.3, redirecionamentos desativados e
  CA privada opcional por origem. Os logs da API usam mensagens fixas.
  O CLI de operação exibe convites e a lista de dispositivos sob comando
  explícito. O template systemd aponta para segredos externos.
  [Transporte](../android/app/src/main/java/app/keevo/sync/SyncTransport.kt) ·
  [Template systemd](../server/deploy/keevo.service)

## Execuções e limites

As execuções de teste usaram uma extração temporária de
`git archive v0.4.0-rc.3`, cache de ferramentas local e fixtures sintéticas.
O Gradle 8.11.1 local foi invocado com JDK 17, `--offline`, `--no-daemon`,
dois workers, heap de 2 GiB, compilador Kotlin em processo e timeout de
12 minutos. Os comandos abaixo mostram as tarefas efetivamente tentadas.

```sh
gradle -p android :core:test :app:testDebugUnitTest --offline --no-daemon --max-workers=2
gradle -p android :app:lintDebug :app:assembleDebug --offline --no-daemon --max-workers=2
gradle -p server test :core:test installDist --offline --no-daemon --max-workers=2
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s server/tools -v
git diff --check v0.4.0-rc.2 v0.4.0-rc.3
```

| Verificação | Resultado da primeira tentativa |
| --- | --- |
| Core e servidor no JVM | 77 e 10 verdes. Compilação direta com Kotlin 2.1.20, plugin de serialização e dependências em cache. Execução com JUnit 4.13.2 via `org.junit.runner.JUnitCore`, incluindo os testes Ktor em memória. Limites de 1 GiB por JVM, quatro CPUs lógicas para dimensionamento da JVM, 180 s por compilação e 120 s por suíte. |
| Ferramenta de backup | Seis testes verdes por `unittest discover`, com limite de 60 s. |
| SQL Room 4 → 5 e OPSEC | Ensaio sintético e triagem de caminhos/conteúdo com Python, cada um com limite de 30 s. `git diff --check` da tag anterior até a RC.3 passou. |
| Gradle, lint e Dev APK | `java.net.SocketException: Operation not permitted` ao iniciar o processo de uso único do Gradle. O erro se repetiu com ajustes para execução no mesmo processo. Uma sondagem local confirmou a restrição de criação de sockets IPv4 e IPv6. A suíte Android, o lint, o empacotamento Dev e `installDist` ficaram sem resultado. Sem APK gerado nesta árvore de auditoria para examinar. |
| Instalação, TLS e assinatura | Pendentes nesta auditoria a instalação em aparelho ou emulador, o TLS em loopback no cliente Android, a verificação do manifesto mesclado e do APK, e a conferência do binário e da assinatura oficiais. Os registros anteriores ficam em [estado.md](estado.md). |

Na primeira tentativa, o relatório ficou como alteração local por causa
da restrição de escrita em `.git`. Foram usados a tag local, artefatos
temporários e dados sintéticos.

## Validação isolada complementar

As suítes Gradle em namespace com loopback passaram no mesmo código da tag
auditada, com 77 testes de core, 96 Android e 10 do servidor. Lint, assembleDebug
e installDist também passaram.

Os APKs Dev e oficial preexistentes da RC.3 tiveram SHA-256 e integridade ZIP
conferidos. A inspeção confirmou os identificadores esperados e versionCode 9,
as permissões oficiais equivalentes às da RC.2 e a mesma assinatura oficial.
A triagem estática do conteúdo desses APKs não encontrou os padrões de segredos
e arquivos privados pesquisados. O APK do build isolado foi temporário.

Os ensaios de instalação permanecem registrados em [estado.md](estado.md).
Esta complementação não repetiu instalação em dispositivo ou emulador.
