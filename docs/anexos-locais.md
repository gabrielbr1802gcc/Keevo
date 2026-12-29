# Anexos e recuperação do pareamento após a RC.4

Trabalho local sobre `8413b74`. Room 7, SQLite 3, protocolo financeiro v1,
extensão `attachments-v1`, JSON financeiro 4 e ZIP portátil 1 permanecem iguais.
O aplicativo continua compatível com o backend `63a1201`.

## Transferências

Na RC.4, Dev e Official usavam a mesma fila. A consulta ordenava primeiro os
pedidos explícitos, mas acontecia depois da paginação, exclusões e envios,
com orçamento de oito operações ou 55 segundos por execução. O trabalho único
tinha atraso inicial de três segundos e política KEEP. Um trabalho anterior em
espera podia absorver uma nova solicitação. Sem registros dos dois aparelhos
não é possível atribuir o tempo observado a uma rede ou versão específica.

Agora o toque verifica o SHA-256 local e grava o pedido em Room se precisar
dos bytes. O aplicativo inicia o GET diretamente em um dos dois espaços de
transferência manual. O worker atende pedidos persistentes antes das outras
operações e mantém o download automático restrito ao Wi-Fi. Transferências
do mesmo SHA-256 compartilham a operação em curso. Pedidos manuais seguem
a seleção de Wi-Fi, Ethernet ou VPN. Sem pareamento não há conexão.

A tela mostra o estado do objeto. O percentual usa o tamanho dos metadados
validados e só chega a 100 após instalação. A abertura usa a URI de leitura
do FileProvider. O visualizador só é lançado com a tela ainda ativa. Se a
conexão voltar depois de sair da tela, toque novamente para visualizar.
Quando o aplicativo pareado está em primeiro plano, a retomada da atividade
ou a mudança da rede elegível reavalia os pedidos manuais persistidos.
Em segundo plano, o WorkManager segue as regras de espera do Android.
O trabalho interrompido recomeça do início. A fila sobrevive ao processo.
O estado transitório de progresso e falha fica em memória.

Abrir um original acionava o mesmo estado de espera do salvamento e alternava
o estado habilitado dos botões no cabeçalho. Agora a abertura e os indicadores
de transferência são independentes do salvamento. O aplicativo escolhido para
visualizar o original controla seus próprios ícones.

## Retenção, limpeza e ZIP

- **Visualizar** usa o original local íntegro, inclusive sem rede. Por padrão,
  um novo download para visualização é temporário. Em **Ajustes → Anexos**
  é possível manter as próximas visualizações offline e ativar o download
  automático por Wi-Fi.
- **Baixar** fixa o objeto offline. Um original temporário íntegro é promovido
  sem transferência. O download automático também fixa o original.
- **Liberar cópia offline** retira somente os bytes locais após confirmação.
  A lixeira remove o vínculo com o lançamento, sujeita à permissão de exclusão.

O cache é lógico e fica no CAS privado. Existe um arquivo por hash. A política
fica nas preferências locais e a ausência de marcação protege os arquivos das
versões anteriores como persistentes. A limpeza é explícita. O Android não
decide quando apagar esses originais. Liberar um arquivo impede que o Wi-Fi
o baixe novamente até novo pedido explícito.

O total mostra os objetos publicados no CAS. A estimativa de espaço liberável
exclui objetos com vários vínculos, lançamentos inativos, arquivos exclusivos
do aparelho, rascunhos, recuperação, tombstones, pendências, conflitos e objetos
sem revisão confirmada no conjunto atual. O valor é um limite superior.
Para cada candidato o Keevo exige leitura HTTPS autenticada e confere tamanho
e SHA-256 em streaming. Isso pode trafegar o tamanho integral do objeto.
Nenhum arquivo adicional é gravado. Depois da verificação, o app reavalia a
sessão, as referências e as proteções na transação local antes de liberar os
bytes. Uma falha pode interromper a operação após lotes já verificados.
Não há exclusão remota ou coleta de lixo. O operador continua responsável
por backups do servidor mesmo após uma verificação bem-sucedida.

O ZIP usa o mesmo CAS, incluindo objetos temporários, e exclui o perfil.
A limpeza aguarda a gravação do ZIP. Se faltar algum original, baixe-o
pelo clipe do lançamento e repita a exportação. Um ZIP incompleto não é
confirmado. Mantenha uma cópia completa antes de desinstalar.

## Reinstalação ou substituição de dispositivo

1. Opcionalmente, em **Ajustes → Sincronização privada**, exporte o perfil
   configurado para um arquivo JSON privado, separado do backup financeiro.
   O arquivo revela a origem HTTPS, a CA pública se usada e as preferências
   de retenção e Wi-Fi. Não contém convites, tokens, UUID de aparelho ou
   chaves. O perfil usa a origem como identificação.
2. Se necessário, restaure o ZIP antes do pareamento. O ZIP permite usar os
   dados offline independentemente da existência de um servidor.
3. Importe o perfil com o app desvinculado. Compare a origem e a impressão
   digital da CA por um canal confiável. Confirme e teste a conexão TLS.
   A importação não autentica o aparelho.
4. O operador confere o UUID antigo em `keevo-server devices` e executa
   `keevo-server replace-device DEVICE_UUID --confirm`. O novo comando exige
   a distribuição atualizada da CLI. O serviço HTTP existente pode continuar
   em execução. Consulte a [recuperação de interrupções](../server/README.md#replacing-a-lost-pairing).
5. Use o convite novo em **Entrar em conjunto existente**. O mesmo nome
   pode ser usado. O histórico compartilhado do servidor assume a posição
   ativa. Guarde o ZIP e reconcilie previamente alterações exclusivamente
   locais. A substituição não transfere permissões de propriedade de uploads
   interrompidos, credenciais ou operações pendentes do antigo aparelho.
