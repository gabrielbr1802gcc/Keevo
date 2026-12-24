# Sincronização privada do Keevo

Base de desenvolvimento `4323d2c`. A versão pública `c777f4c` continua sendo a
referência para Room 1. O Room 2 já separa lançamentos, cadastros, procedimentos,
metadados Drivvo, filtros e preferências. Sua migração preserva IDs e centavos,
usa FKs e verifica equivalência antes de confirmar. O backup lógico 4 e leitores
1–4 continuam contratos de portabilidade. [Estrutura e testes Room 2](normalizacao-room-2.md)

A identidade do conjunto é um UUID criado e guardado pelo servidor. O slot ativo
local é projetado em agregados tipados com as identidades já existentes. Despesa,
procedimentos e origem de um lançamento formam um agregado. O slot de recuperação,
a tabela legada, tema, ocultação, filtros, presets, preferências do veículo e
estado de notificações ficam no aparelho. O servidor valida o conjunto resultante
com o core Kotlin, incluindo vínculos, centavos e totais dos procedimentos.

| Operação v1 | Contrato |
| --- | --- |
| `POST /v1/pair` | Convite de uso único, criado no terminal administrativo e válido por dez minutos. Retorna UUID do conjunto, UUID do dispositivo e token aleatório individual. |
| `POST /v1/datasets/{id}/push` | Bearer individual, UUID da operação e mutações com chave, revisão esperada e valor. O lote é validado e confirmado integralmente. |
| `GET /v1/datasets/{id}/pull?after=N` | Devolve o próximo lote atômico em ordem de commit, seu cursor e indicador de continuidade. `0` inicia a leitura. |

Cada agregado começa na revisão 1 e cresce por atualização confirmada. `null` no
valor é tombstone. Um ID excluído nunca é reutilizado. Um lote com revisão antiga
recebe HTTP 409 e os IDs conflitantes, sem gravação parcial. O cliente pode ler a
versão remota pelo cursor. Relógios dos dispositivos não escolhem a versão vencedora.
O servidor autoriza antes de consultar o recibo da operação. Repetir o mesmo UUID
com o mesmo conteúdo devolve seu cursor original. Usar o UUID com outro conteúdo
é erro. `requireEmpty` protege a publicação inicial contra dois aparelhos tentando
iniciar o mesmo conjunto.

Estado atual, log de lotes e recibo idempotente são escritos na mesma transação
SQLite. Tombstones, log e recibos permanecem retidos nesta etapa. O cursor é um
inteiro crescente interno ao conjunto, distinto da revisão por agregado. Um cursor
à frente do servidor é rejeitado. Uma restauração do servidor que retrocede dados
exige reconciliação operacional antes de reativar clientes. Compactação e retenção
com aceleração por snapshot exigem outro contrato.

O protocolo limita cada requisição de mutações a 8 MiB e 20 mil agregados, com até 256 KiB por agregado. Uma página
pull transporta um único lote, sem romper seus vínculos. Um histórico que exceda o
limite em sua primeira publicação exige um fluxo futuro de importação por estágios.
O contrato não transporta backups. Mudanças futuras de agregados requerem versão
explícita de API e conversões compatíveis.

O backend aceita somente TLS 1.2/1.3 em endereço privado configurado. Credenciais de
TLS ficam fora da árvore. Convites e tokens gerados por CSPRNG ficam representados
por hashes no banco do servidor, e revogação é aplicada a cada transação. Não há
logs de corpos, tokens ou dados financeiros. [Implantação systemd](../server/README.md)

## Android

A branch de sincronização adiciona uma migração física Room 2 → 3. Ela cria apenas
`sync_session`, `sync_remote`, `sync_outbox` e `sync_pending_chunks`. O Room encadeia a migração anterior
1 → 2 com essa etapa. O banco ativo continua relacional, com a mesma API Ledger
para as telas. Cada modificação compartilhada marca suas chaves na outbox dentro
da transação de `LedgerStore`. Preferências e filtros não geram envio.

O cliente persiste o lote com seu UUID antes do push. O corpo é dividido em blocos para respeitar o limite por linha da janela de cursor Android. Quando uma resposta se perde,
repete o mesmo lote. Cada pull aplica os dados, a revisão remota, a limpeza da
outbox e o novo cursor na mesma transação. A confirmação do servidor não elimina
uma edição feita durante o envio. A projeção tem ordem determinística quando
dispositivos gravam posições iguais em uma lista.

Em **Ajustes → Sincronização privada**, o primeiro aparelho pode publicar seu
histórico num conjunto vazio. Os seguintes escolhem entrar num conjunto existente.
A entrada guarda uma cópia de recuperação do estado local no momento em que a
réplica recebida é aplicada. Enquanto o servidor estiver vazio ou indisponível,
os dados locais permanecem disponíveis. Preferências e filtros continuam locais,
com referências inexistentes removidas quando necessário.

Uma edição remota sobre uma chave com edição local diferente, ou um conjunto
mesclado que viole os vínculos, pausa a sincronização. O usuário pode desvincular
o aparelho e manter a versão local, ou confirmar **Receber versão do servidor**.
A segunda opção recebe novamente o histórico incremental e guarda o estado local
anterior no slot de recuperação. Esse slot mantém uma cópia, como nas restaurações
locais. A versão remota e o histórico aceito permanecem no servidor. Para recuperar
uma cópia antiga como dados ativos é preciso desvincular primeiro. O app recusa uma
restauração JSON enquanto estiver pareado para evitar propagação de um rollback
local. Não há resolução automática por campo nem tela de comparação de valores
conflitantes nesta etapa.

O aparelho guarda credenciais criptografadas com AES-GCM e chave do Android
Keystore, fora dos backups do Keevo. A conexão recusa HTTP e redirecionamentos,
e usa validação TLS do Android para cadeia e nome. Para CA privada, instalar a
CA de confiança no aparelho e usar o nome ou IP presente no SAN. A configuração
Android aceita CAs do sistema e CAs que o usuário instalou. A validação do nome
continua ativa. [Configuração de segurança de rede Android](https://developer.android.com/privacy-and-security/security-config)

O WorkManager agenda tentativas periódicas de 15 minutos e tentativas manuais.
Android pode adiar a execução. A tentativa seleciona Wi-Fi, Ethernet ou VPN e
usa a rede selecionada ao abrir a conexão. Ela não depende da restrição
`CONNECTED` do WorkManager, que pode exigir internet validada mesmo com LAN útil.
O app sem pareamento funciona localmente e não agenda sincronização.
[Implementação da restrição AndroidX](https://android.googlesource.com/platform/frameworks/support/+/634a5bba5824bd84205c3854c682a87b5aa31b71/work/work-runtime/src/main/java/androidx/work/impl/constraints/controllers/ContraintControllers.kt)

O sistema mantém a retenção de tombstones e recibos sem limpeza automática para
permitir retomadas. Dimensionar disco e backups do serviço tendo o log em conta.
O servidor é destinado a um conjunto privado e pequenos grupos de dispositivos.
Ambientes com volumes grandes precisam de limites de retenção e bootstrap paginado.

## Verificação executada

Com JDK 17 e dependências locais, as suítes passaram com 77 testes de core,
79 Android/Robolectric e 4 do servidor. Lint Android registrou zero erros e nove
avisos. Entre eles estão a aceitação deliberada de CAs instaladas pelo usuário,
a versão de serialização compartilhada com o core e o uso de commit síncrono para
confirmar a gravação da credencial cifrada. O APK debug e a distribuição do servidor
foram compilados localmente.

```sh
./android/gradlew -p server test :core:test installDist --offline --no-daemon
./android/gradlew -p android :core:test :app:testDebugUnitTest --offline --no-daemon
./android/gradlew -p android :app:lintDebug :app:assembleDebug --offline --no-daemon
```

O processo real Ktor passou pelo teste de HTTPS em loopback com certificado
sintético, incluindo rejeição por CA não confiável, hostname incompatível e conexão
em texto claro. Os testes Room cobrem a cadeia 1 → 2 → 3 e a migração 2 → 3 com
histórico preenchido, além de lotes persistidos maiores que 2 MiB. Keystore, troca
de rede, WorkManager em segundo plano e sincronização nas redes reais ainda
requerem teste em aparelhos no ambiente de destino.
