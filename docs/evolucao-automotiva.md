# Evolução automotiva — plano local

Plano da evolução entregue na 0.3.0. O refinamento posterior 0.3.1 é registrado em produto, arquitetura, etapas e estado.

1. Estender modelos com defaults: veículos, motoristas, combustíveis/unidades, estabelecimentos, procedimentos e origem externa. JSON lógico 3, preservando schemas 1/2; tabela Room permanece 1.
2. Configurações por subpáginas, gestão centralizada e seleção persistente de veículo, sem criação inline. Rascunhos de lançamentos permanecem montados ao abrir a gestão.
3. Timeline mensal compacta e métricas compartilhadas; abastecimento e manutenção com itens; animação breve do hub respeitando a escala do sistema.
4. JSON Drivvo por arquivos locais, agrupamento/mapeamento de veículos, prévia e conflitos, sem substituir Ledger. CSV preservado.
5. Testes sintéticos de migração, domínio, importadores, persistência e UI, lint e release local com versão atual. Revisar conteúdo privado antes de qualquer commit/push futuro.

Referências visuais e PDFs foram inspecionados localmente. Na inspeção inicial, há esquema em References/ e imagens/PDFs/ZIPs em References/refs; os dois JSONs de registros não estão presentes. Não afirmar validação contra esses arquivos enquanto ausentes. Originais não são modificados e não entram no Git.

Os JSONs foram disponibilizados posteriormente. Foram usados exclusivamente como estudo semântico em execução temporária/memória, com saída agregada e sem persistir registros reais. References/ permanece ignorado e não distribuído.
