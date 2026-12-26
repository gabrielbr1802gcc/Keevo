# Backup completo do Keevo

Abra **Ajustes → Dados e privacidade**. **Exportar backup completo** salva um
arquivo `.keevo.zip` com o histórico financeiro e os anexos dos lançamentos
ativos. Faça download dos originais remotos antes de exportar. A exportação
falha se algum original do conjunto selecionado estiver ausente ou corrompido.

**Restaurar backup completo** abre uma prévia após verificar o arquivo inteiro.
Confirme para substituir os dados ativos e os vínculos dos anexos. A operação
funciona em uma instalação sem servidor. Um aparelho pareado precisa ser
desvinculado antes da restauração. **Dados e privacidade** informa essa condição
e desabilita as ações de restauração enquanto houver pareamento. O app mantém
uma cópia do estado anterior, acessível por **Recuperar estado anterior à restauração**.

O **JSON financeiro** continua disponível e compatível com os schemas lógicos
1 a 4. Ele não inclui originais nem metadados de anexos. Restaurar somente o
JSON preserva os anexos já armazenados no aparelho. Os dois tipos de arquivo
são privados e não são criptografados pelo Keevo.

## Formato `keevo-archive`, versão 1

| Entrada ZIP | Conteúdo |
| --- | --- |
| `manifest.json` | Campos `format`, `version`, `ledger`, `attachments` e `objects`. `ledger` e cada elemento de `objects` têm `sha256` e `size` em bytes. |
| `ledger.json` | Envelope financeiro Keevo, com validação pelas mesmas regras do JSON tradicional. |
| `objects/<sha256>` | Um arquivo por hash, em hexadecimal minúsculo de 64 caracteres. Referências distintas podem apontar para o mesmo objeto. |

Cada referência em `attachments` contém ID, lançamento, SHA-256, nome,
MIME, tamanho e instante de inclusão. Credenciais, dispositivos, cursores,
tombstones, rascunhos e fila de sincronização ficam fora do ZIP. Ao restaurar,
os anexos passam a pertencer à instalação local, sem vínculo com um servidor.

O leitor aceita somente as entradas declaradas, com nomes exatos. Caminhos
inesperados, diretórios, entradas repetidas, objetos extras ou ausentes e
referências a lançamentos inexistentes invalidam a prévia. Nomes internos
nunca viram caminhos no disco. A verificação confronta tamanho, CRC do ZIP,
SHA-256 e assinatura básica de formato dos originais. A verificação de conteúdo
detecta corrupção e o arquivo permanece sem assinatura de origem.

O contêiner usa ZIP convencional de um volume, sem comentários ou ZIP64.
O leitor limita o diretório central antes de abri-lo. O manifesto admite até
16 MiB, o JSON financeiro até 20 MiB, cada objeto até 20 MiB e o conjunto de
objetos até 2 GiB. Há limite de 10 mil referências e de 2 GiB mais 64 MiB para
o contêiner completo. Os limites valem também durante a leitura expandida.

## Atomicidade e espaço temporário

Os anexos passam por blocos de 64 KiB. Para a prévia, o app mantém uma cópia
privada do ZIP enquanto valida e prepara os objetos. Isso requer espaço
temporário para o contêiner e os originais únicos. Ao validar, ele libera a
cópia do ZIP. Cancelamento e erros durante o fluxo removem o preparo local.
A exportação monta e valida o ZIP localmente antes de copiar para o destino
escolhido no seletor do Android. Se o processo for encerrado antes da limpeza,
o primeiro uso do backup completo após reiniciar o app remove os temporários
abandonados na área privada de preparo. Originais instalados no CAS continuam
disponíveis para a recuperação. Uma interrupção durante a cópia ao destino pode
deixar um ZIP incompleto no provedor de documentos. A validação recusa esse ZIP
antes da prévia.

Na confirmação, o app instala os objetos verificados no CAS e confirma as
referências junto com o Ledger em uma transação Room. Uma interrupção pode
deixar um objeto íntegro sem referência. Os registros ativos e a recuperação
anterior só mudam se a transação terminar. Room 7 acrescenta as tabelas de
referências da recuperação, sem migrar os bytes de anexos nem modificar a API
financeira. Builds anteriores que usam Room 6 não abrem um banco no Room 7.

[Seletor de documentos do Android](https://developer.android.com/training/data-storage/shared/documents-files) ·
[Segurança de caminhos ZIP no Android](https://developer.android.com/privacy-and-security/risks/zip-path-traversal)
