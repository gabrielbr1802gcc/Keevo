# Plano de implementação

## 0 — Preparação (concluída)

Especificação, AGENTS.md, índice e duas skills locais concluídos. O estado da implementação está em [estado.md](estado.md).

## 1 — Base Android e primeira fatia utilizável

Validar toolchain e versões; criar projeto independente, tema escuro e navegação. Implementar banco, categorias iniciais, pagamentos, compra de Casa e histórico persistente. Incluir edição, exclusão e validação. Critério: registrar uma compra offline, reiniciar e recuperar os mesmos dados.

## 2 — Portabilidade antes da distribuição

Implementar JSON versionado, exportação pelo seletor de arquivos e restauração validada/transacional. Migrações preservam dados. Critério: exportar cadastros, registros e preferências; restaurar em instalação limpa e comparar conteúdo; arquivo corrompido ou incompatível não altera o banco.

## 3 — Casa e Carro completos no escopo inicial

Separar espaços; categorias e pagamentos configuráveis; veículos e abastecimentos; estabelecimento, hora editável e localização opcional. Configurar histórico e tela inicial. Critério: negar localização e ainda concluir compra; nenhuma consulta de Casa mistura Carro por padrão.

## 4 — Relatórios iniciais

Totais e gráficos por período, categoria e estabelecimento; filtros de espaço, pagamento e veículo. Alternar frequência e valor. Critério: total do gráfico corresponde aos registros elegíveis; maior gasto e maior frequência podem apontar estabelecimentos diferentes.

## 5 — Entrega instalável e GitHub

Validar jornada offline em emulador/dispositivo e atualização mantendo dados. Gerar APK, documentar instalação e limitações, escolher licença/nome, preparar publicação com descrição sucinta e revisar arquivos/metadados públicos. Verificar credenciais e ferramentas disponíveis para GitHub somente quando necessário. Não afirmar publicação ou instalação sem verificar o resultado.

A primeira versão pública deve cobrir etapas 1 a 4, com backup JSON operacional. APK de debug pode servir para teste identificado como tal; distribuição durável exige estratégia de assinatura. Guardar chave privada fora do repositório.

## 6 — Evoluções independentes

CSV filtrado; presets avançados; rateio e itens; contas recorrentes e vencimentos; parcelas/faturas sem dupla contagem; anexos; lembretes locais; indicadores de consumo veicular quando houver dados adequados. Ordenar conforme uso real, sem bloquear a base.

## 7 — Sincronização opcional

Definir serviço/modelo de confiança e uso em família. Implementar protocolo, conflitos, exclusões e segurança somente depois de validar backup e migrações. Critério: operar offline e reconciliar dois dispositivos sem perda ou duplicação; comportamento de conflitos documentado.

## Verificação por entrega

Registrar comandos reais de build/teste e limitações do ambiente. Automatizar regras monetárias, persistência e recuperação; testar permissões e arquivos na plataforma. Capturas e demonstrações usam dados fictícios. Cada entrega relata recursos concluídos e pendências concretas.

## Progresso da versão 0.1.0

Etapas 1 a 4 implementadas e verificadas por testes JVM/Android simulados. A etapa 5 inclui APK release assinado e publicação do código e artefato no GitHub; validação de instalação/atualização no celular permanece pendente por falta de aparelho conectado. Etapas 6 e 7 permanecem futuras. A assinatura original deve ser preservada em todas as próximas releases.

## Progresso da versão 0.2.0

Revisão de navegação (Carro/Despesas e + central), formulários por tipo, cálculo automático de abastecimento, médias por tanques completos, lembretes e importação CSV do Drivvo. Compatibilidade do banco e backup da 0.1.0 validada com fixtures sintéticas. README convertido para inglês por pedido do usuário. Conferir resultados finais e limitações em estado.md. Exportação CSV, sincronização e recursos posteriores seguem no plano.

## Evolução automotiva 0.3.0

A: modelos/catálogos/migração lógica 3, mantendo Room 1. B: gestão centralizada, subpáginas e veículo ativo persistente. C: timeline mensal, serviços com itens, formulário e animação do hub. D: JSON local com mapeamento/prévia/conflitos, preservando CSV. E: testes, lint/build local e revisão privada. Resultados reais e limites em estado.md.

A 0.3.0 foi publicada após autorização, validação automatizada e revisão de privacidade. A validação em aparelho permanece pendente e declarada; referências e arquivos pessoais continuam excluídos da distribuição.

## Refinamento 0.3.1

- Formulários fixos por tipo, check no header, proteção contra descarte/envio repetido e Switch de tanque cheio.
- Abastecimento compacto, posto pesquisável, motorista/pagamento visíveis, referência histórica de hodômetro.
- Veículos com acesso direto e seleção centralizada; Configurações com header independente; pesquisa local integrada ao histórico.
- Validação semântica dos JSONs originais em memória e aviso de normalização monetária; sem conversão de arquivos privados.
- Publicação condicionada a testes/lint/build, assinatura estável e revisão de privacidade do código e APK.

## Refinamento contextual 0.3.2

- Combustíveis configurados, padrões do veículo e preservação de escolhas manuais.
- Tela única de seleção/cadastro de postos e estabelecimentos, com identidade e uso recente.
- Pagamento opcional preservando marcador e registros Drivvo; desconto histórico sem campo no abastecimento.
- Períodos Mês/Ano/Total com métricas existentes e presets compatíveis.
- Validação automatizada e revisão de privacidade antes de commit/push. Publicação 0.3.2 autorizada posteriormente pelo usuário, com APK assinado e checksum.

## Desenvolvimento pós-0.3.2

- Setores opcionais por estabelecimento e inferência por evidência, sem alterar registros financeiros antigos.
- Seletores contextuais e gestão separada de postos; demais locais por frequência/setores, sem filtros novos.
- Captura pontual compartilhada com posição da despesa independente do cadastro permanente.
- Outras direto com descrição; motivo fora da UI; valor/pagamento responsivos.
- Evolução mensal, proporções e comparação automotiva com seleção financeira única.
- Backup lógico 4, leitura dos anteriores, Room 1; app permanece 0.3.2/code 5. APK local assinado solicitado. Commit/push autorizados, sem nova release.

## Entrega 0.3.3

Refinar cores, navegação independente de Ajustes, cadastro de localização e gráficos
por contexto/período. Preservar preview, Room 1/JSON 4, importadores e assinatura.
Validar testes, lint, APK e privacidade antes de integrar e publicar v0.3.3/code 6.
A normalização relacional da auditoria e toda sincronização continuam em etapas
futuras, dependentes de solicitações próprias.

## Normalização local após 0.3.3

Implementar e validar Room 1→2 antes da futura sincronização. Esta etapa cobre somente
persistência atual, compatibilidade de backups, integridade financeira/referencial
e recuperação transacional. Mantém o contrato Ledger para a UI. Receitas, parcelas,
recorrências financeiras, anexos e sincronização permanecem etapas próprias, sem
tabelas especulativas. Publicação de release depende de nova autorização.

## Proposta de evolução financeira

O [modelo financeiro futuro](future-finance.md) propõe etapas para receitas,
parcelas, faturas e recorrências, com opções de produto, compatibilidade,
recuperação e critérios de aceitação.
