# Estado da versão 0.2.0

## Entrega

- Navegação Carro/Despesas no seletor central superior; Casa é um tipo dentro de Despesas. IDs e enum HOME continuam compatíveis com o banco antigo.
- Barra inferior flutuante arredondada, + central grande e acessos a histórico, relatórios, lembretes e ajustes. Barras de gráficos arredondadas com animação e gradiente.
- Hub de lançamentos com Casa, Abastecimento, Serviços, Alimentação, Outras e Lembrete; abas por tipo e detalhes opcionais recolhidos.
- Abastecimento com veículo/data/hora discretos e editáveis, seleção de combustível, hodômetro, preço/L + litros + total na mesma linha. Os dois últimos campos editados calculam o terceiro; fallback para fontes ampliadas/telas estreitas.
- Tanque completo/parcial obrigatório no abastecimento. Médias full-to-full, somando parciais intermediários e reiniciando quando falta leitura/abastecimento ou há regressão do hodômetro. km/dia histórico dos intervalos válidos, sem estimativa de autonomia.
- Importador CSV do Drivvo em Ajustes, com seleção de veículo/pagamento, prévia, associação de colunas, formato numérico/data e confirmação. Acrescenta dados transacionalmente, preservando o banco atual. Reimportação usa fingerprints e ocorrências para evitar duplicação sem apagar compras legítimas iguais no mesmo export.
- Lembretes por data/quilometragem e avisos locais opcionais. Lembrete mensal de calibragem editável, adiável e desativável; nenhuma marcação de pneus nos abastecimentos. Notificações genéricas, sem repetir o mesmo vencimento, abrem a lista de lembretes sem esconder itens pelo contexto anterior.
- JSON schema 2 com migração de backups e registros da 0.1.0, preferências e lembretes. Room schema 1 preservado, sem reset ou reinstalação.
- README em inglês; interface em português. Pacote app.keevo e chave original preservados; versionCode 2.

## Verificação

Com JDK 17, Gradle 8.11.1 e SDK Android 35:

```sh
cd android
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --no-daemon
```

53 testes passaram: 37 de domínio/CSV/médias/JSON, 6 de SQLite/migração/recuperação, 7 de interface, 2 de notificações e 1 da MainActivity. A análise Android passou sem erros; avisos de versões mais recentes de dependências e recomendações de estilo não impedem o build. A suíte cobre dinheiro/relatórios/JSON, migração de um banco 0.1.0 preenchido, persistência e recuperação, CSV PT/EN com seções/aspas/multilinha/decimais/datas/unidades inválidas/reimportação, cálculos de combustível e intervalos, lembretes, notificações sem repetição e fluxos Compose com fonte ampliada. Fixtures são inteiramente fictícias. Capturas de telas foram renderizadas nos testes para revisar navegação e formulário de abastecimento.

A validação Android é feita com Robolectric. Não há celular ou emulador conectado; instalação e atualização reais, GPS, seletores de arquivos e entrega de avisos sob restrições do fabricante precisam de conferência em aparelho. A assinatura da release é comparada com a 0.1.0 e seu checksum acompanha o APK.

## Limitações

O importador foi validado com CSVs sintéticos representando cabeçalhos PT/EN, não com o arquivo pessoal do usuário. Formatos ainda não reconhecidos são recusados antes de gravar; associação manual de colunas está disponível nas tabelas reconhecidas. Datas sem fuso usam o fuso do celular; sem hora, meia-noite. km/L/BRL apenas, sem conversão de unidades/moedas. Receitas, recargas elétricas, múltiplos combustíveis, serviços sem custo e outras estruturas não suportadas são rejeitados/relatados. Importar só linhas válidas exige escolha explícita. Exportação alterada na origem não é reconciliada automaticamente com registros anteriores.

Lembretes não são alarmes em horário exato. WorkManager verifica aproximadamente a cada 24 horas e após alterações quando os avisos estão ativados; Android/OEM pode adiar a execução. Quilometragem depende da última leitura registrada. Repetições são reagendadas pela ação de lembrar novamente; cada alvo vence e avisa uma única vez. Avisos são desligados por padrão e dependem da permissão do sistema.

Não há sincronização, exportação CSV, receitas, estornos/reembolsos, parcelas, faturas, contas recorrentes, anexos ou múltiplos pagamentos/categorias numa mesma despesa. Gráficos são barras por categoria/local/mês/pagamento. Apenas BRL.

O armazenamento continua como documento validado por transação Room, limitado a 20 MB, com relatórios em memória. Tabelas normalizadas e migrações devem preceder grandes históricos e sincronização. Não há criptografia adicional de banco/JSON; backup automático do Android está desativado. WorkManager acrescenta permissões de agendamento/boot e o app solicita notificações opcionalmente; não há permissão de internet.

## Distribuição

[Repositório](https://github.com/gabrielbr1802gcc/Keevo) · [Releases](https://github.com/gabrielbr1802gcc/Keevo/releases).

Licença GPL-3.0-only. Somente APK assinado, checksum e código são públicos. Chave/configuração de assinatura, arquivos CSV pessoais, bancos e backups permanecem fora do Git. Instalar a nova versão por cima da 0.1.0, sem desinstalar; exportar JSON como cópia adicional antes de atualizar.
