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
| `GET /v1/datasets/{id}/permissions` | Retorna apenas as permissões da credencial ativa no conjunto. O campo JSON `permissions` contém as letras concedidas, ou `-`. |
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

## Permissões por dispositivo

O operador atribui `r` (ler), `c` (criar), `u` (alterar) e `d` (excluir)
pelo CLI no servidor. Elas valem para todos os agregados compartilhados daquele
dispositivo no conjunto. O operador pode limitar o próprio convite para aplicar a
política desde o pareamento. A migração SQLite 1 → 2 conserva tokens, cursores,
recibos e convites. Dispositivos e convites existentes começam com `rcud`.
As mensagens originais de pareamento, push e pull continuam iguais.

O servidor relê a credencial e os direitos na transação de cada operação. Um
push precisa de todas as permissões exigidas pelo lote. A revisão de origem é
conferida com a linha existente antes da gravação. Uma recusa por permissão
retorna HTTP 403 com `permission_denied` e os direitos atuais no cabeçalho
`Keevo-Permissions`. Credencial inválida ou revogada retorna HTTP 401. Um
reenvio idêntico de uma operação já confirmada pode recuperar seu recibo enquanto
a credencial estiver ativa, ainda que a permissão de escrita tenha mudado.
Alterações de permissão e revogação serializam com os lotes. Uma resposta
autorizada antes da revogação pode terminar de chegar ao cliente.

O Android consulta os direitos por HTTPS e mantém a última resposta no Room 4,
fora dos backups. Em servidor antigo que retorna 404/405 nessa consulta, usa a
política legada quando ainda não há direitos registrados. Clientes antigos
continuam pareando e sincronizando com os direitos padrão. Eles recebem as
recusas do servidor quando limitados, com a interface de erro da versão antiga.

O Android requer `r` para sincronizar, pois precisa baixar as revisões e
confirmar os próprios lotes pelo cursor. Restringir leitura futura não apaga o
histórico já baixado. A interface limita criação, salvamento, exclusão e os
controles principais dos cadastros. Operações compostas, como vincular um novo
estabelecimento ou acrescentar um lembrete, exigem todos os verbos envolvidos.
Preferências locais e exportação seguem disponíveis.

Uma recusa preserva o Ledger, a outbox e o lote preparado com o UUID original.
O perfil fica pausado. A próxima sincronização consulta os direitos novamente e
retoma após mudança das permissões relevantes. O operador também pode conferir
as permissões sem autenticar como o aparelho. Enquanto o primeiro download de um
conjunto estiver pendente, o app preserva o histórico atual e aguarda antes de
aceitar novas alterações compartilhadas.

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

### Diagnóstico e comparação

Em **Ajustes → Sincronização privada**, abra o menu de três pontos e ative
**Exibir diagnóstico** para ver o painel abaixo dos controles. A preferência
vem desativada e fica somente neste aparelho, fora dos backups e da sincronização.
O painel mostra o último ciclo concluído, a contagem de chaves distintas
na outbox, estado atual, permissões,
motivos predefinidos e protocolo v1. Dados de diagnóstico ficam no aparelho.
Detalhes financeiros aparecem somente ao abrir uma comparação. Tokens,
payloads, nomes e mensagens de exceção ficam fora do diagnóstico.

Uma recusa de push com conflito de revisão confirmado pelo servidor encerra
somente o envelope rejeitado. A outbox permanece. O cliente volta ao pull
para comparar as alterações locais com a revisão recebida. Perda de resposta
mantém o envelope original para reenvio idempotente.

Quando os conflitos de uma página envolvem apenas lançamentos, a página
permanece em blocos no Room 5 e o cursor aguarda a decisão. A comparação
mostra os campos divergentes. Escolhe-se uma versão inteira para cada
lançamento e confirma-se a página em uma transação. Alterações de posição
sem mudança de conteúdo não interferem em um lançamento editado localmente.
Uma mudança local no item ou nos direitos registrados exige atualizar a
comparação. O servidor continua autorizando cada envio.

Escolher o servidor limpa a pendência daquele lançamento. Manter o local
prepara uma nova tentativa com a revisão recebida e exige a permissão
correspondente. Se houver tombstone remoto, manter a cópia local exige
`c` e cria um novo ID. A identidade excluída fica reservada. A escolha não
antecipa revisões ainda não recebidas. O pull continua antes do próximo push,
e uma revisão posterior pode abrir outra comparação. A outbox dos
lançamentos independentes e os envelopes já aceitos ficam preservados.

Conflitos em catálogos, lotes que deixariam vínculos inválidos e falhas
na publicação inicial podem exigir **Receber versão do servidor**. A opção
integral encerra a fila do perfil. Quando a réplica é aplicada, o histórico
ativo anterior fica no slot de recuperação. Esse slot mantém uma cópia,
como nas restaurações locais. Para usar o backup JSON como dados ativos
novamente, desvincule primeiro e reveja as pendências. Consulte o
[procedimento de reconciliação após restaurar o servidor](recuperacao-sync.md).

O aparelho guarda credenciais criptografadas com AES-GCM e chave do Android
Keystore, fora dos backups do Keevo. A conexão usa TLS 1.2/1.3, valida cadeia,
SAN e finalidade do certificado de servidor. O modo padrão usa as CAs de
sistema. A CA privada é importada e confirmada no próprio Keevo e fica restrita
à origem HTTPS do perfil. Consulte [confiança TLS privada](tls-ca-privada.md).

Após uma transação local com mudanças compartilhadas confirmadas, ou ao entrar
em primeiro plano, o app solicita trabalho único com uma janela de quatro
segundos. Eventos próximos usam o mesmo trabalho. Se ele já começou, admite-se
um sucessor para cobrir alterações tardias. A aplicação de lotes remotos e
mudanças de preferências locais ficam fora desse gatilho. O WorkManager mantém o
periódico de 15 minutos e as tentativas manuais. Um mutex serializa as sessões
de rede do periódico, do trabalho por evento e das ações de pareamento.

As tentativas usam Wi-Fi, Ethernet ou VPN e o Android pode adiar sua execução.
A restrição `CONNECTED` pode exigir internet validada mesmo com LAN útil. O
app consulta o pareamento antes de agendar trabalho e antes de abrir conexões
automáticas. Testar HTTPS e parear continuam sendo ações explícitas.
[Implementação da restrição AndroidX](https://android.googlesource.com/platform/frameworks/support/+/634a5bba5824bd84205c3854c682a87b5aa31b71/work/work-runtime/src/main/java/androidx/work/impl/constraints/controllers/ContraintControllers.kt)

Cada execução limita rodadas e usa um orçamento de 60 segundos entre requisições,
com timeout individual de até 30 segundos. Travessias longas continuam com
backoff. Pedidos acima do limite ainda não podem ser fragmentados
automaticamente em lotes relacionais válidos.

O sistema mantém a retenção de tombstones e recibos sem limpeza automática para
permitir retomadas. Dimensionar disco e backups do serviço tendo o log em conta.
O servidor é destinado a um conjunto privado e pequenos grupos de dispositivos.
Ambientes com volumes grandes precisam de limites de retenção e bootstrap paginado.

[Proposta de armazenamento e transferência de anexos](anexos-cas.md)

## Verificação inicial do desenvolvimento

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
requeriam teste em aparelhos no ambiente de destino. A validação posterior está
registrada no [estado da pré-release](estado.md).
