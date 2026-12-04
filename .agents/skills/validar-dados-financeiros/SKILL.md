---
name: validar-dados-financeiros
description: Verifica integridade financeira, backups JSON, migrações e contratos de dados do Keevo. Use ao alterar cálculos, persistência, relatórios ou sincronização.
---

# Preservar dados financeiros

Consultar os contratos em docs/arquitetura.md e invariantes do AGENTS.md. Identificar quais invariantes a mudança pode violar e testar com dados sintéticos. Não usar backup pessoal como fixture.

Para dinheiro, verificar centavos inteiros, arredondamento e moeda; pagamento/fatura não duplica a compra. Para relatórios, confrontar total com registros elegíveis, datas limítrofes e filtros por espaço, local e pagamento. Estabelecimento ausente continua participando do total.

Para JSON, verificar ida e volta de todos os cadastros e vínculos, versões antigas suportadas, rejeição de versão futura, IDs duplicados, relações inexistentes e entrada inválida. Validar antes da gravação e assegurar atomicidade: falha não altera o banco. Restauração integral e mesclagem são operações distintas.

Para Room, manter schemas e testar migração de banco preenchido; nunca substituir falha por limpeza. Para futura sincronização, verificar idempotência, conflitos, exclusão e reconexão; não presumir que timestamp resolve concorrência.

Antes de publicar artefatos, verificar ausência de bancos, backups, coordenadas reais, credenciais e chaves de assinatura nos arquivos destinados ao GitHub e no APK. Relatar o alcance da revisão sem prometer ausência absoluta de exposição. Documentar os comandos executados e riscos concretos restantes.

Para CSV do Drivvo, testar seções, aspas, quebras de linha, decimais, datas, unidades não suportadas e reimportação idempotente. Não omitir linhas inválidas sem opção explícita do usuário. Verificar migração de JSON 1 e banco existente antes de distribuir JSON 2.
