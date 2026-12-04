# Importar JSON do Drivvo

1. Instale a atualização do Keevo por cima da versão anterior, sem desinstalar. Exporte antes uma cópia do backup Keevo.
2. Copie seus arquivos originais `drivvo_fuelData.json` e `drivvo_serviceData.json` para uma pasta privada acessível pelo seletor de arquivos do Android. Não é necessário consolidar nem converter.
3. Em Configurações → Veículos, cadastre os veículos de destino, caso ainda não existam. Importadores nunca criam veículos.
4. Abra Configurações → Dados e privacidade → Importar JSON do Drivvo. Selecione ambos os arquivos (ou importe-os separadamente).
5. Associe cada veículo de origem ao veículo Keevo correto. Mantenha o mesmo escopo de origem nas importações seguintes. Confirme o fuso usado nas datas sem offset.
6. Quando o volume estiver ausente em abastecimentos líquidos simples, ative Derivar volumes ausentes. A fórmula elegível é total monetário em centavos ÷ preço, HALF_UP em três casas. Descontos e casos não suportados impedem derivação; frações de centavo no total externo são informadas na prévia e o original fica preservado.
7. Confira quantidades, totais, duplicatas, conflitos e avisos. Se já importou CSV, revise os candidatos a duplicidade antes de optar por incluí-los. Não confirme destinos compartilhados sem intenção de juntar veículos de origem.
8. Toque Revisar e importar e confirme. A operação acrescenta eventos; não substitui seu banco. Reimportação com a mesma identidade de origem não acrescenta cópias. Importar apenas registros válidos exige escolha explícita.

Não use Restaurar backup JSON Keevo para esse teste: restauração substitui o banco e é um fluxo diferente. Motoristas são opcionais e só podem ser associados a cadastros existentes. Múltiplos procedimentos ficam dentro de uma única manutenção financeira.

Tudo é processado localmente, sem conta, API do Drivvo ou envio dos arquivos. Os arquivos do proprietário em References continuam privados e nunca acompanham o APK ou a release. Seletores de arquivos e importação em dispositivo físico ainda precisam de verificação manual.
