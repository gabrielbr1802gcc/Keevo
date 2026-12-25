# Confiança TLS privada no Keevo

O perfil de sincronização registra uma origem HTTPS, composta de nome ou IP e
porta. O modo **Padrão do sistema** usa as CAs de fábrica/gerenciadas pelo sistema
Android. O modo **CA privada** valida a cadeia usando somente a CA confirmada
para aquele perfil. Uma instalação mantém um perfil pareado por vez.

## Preparar o certificado e conferir a origem

O servidor precisa apresentar um certificado de folha com `serverAuth` em
Extended Key Usage e o nome DNS ou IP no Subject Alternative Name (SAN). Envie
os intermediários ao cliente quando houver. A CA importada precisa estar vigente
com `CA:TRUE` e `keyCertSign`. Exporte apenas o certificado público da CA.

O administrador pode obter a impressão digital em um terminal confiável:

```sh
openssl x509 -in ca-publica.pem -noout -subject -fingerprint -sha256
```

Para um arquivo DER, inclua `-inform DER`. Confirme a impressão digital por um
canal autenticado separado do arquivo recebido. Compare todos os 32 pares
hexadecimais. O certificado de CA é diferente do certificado da folha usado
pelo servidor no TLS.

## Configurar no aparelho

1. Abra **Ajustes → Sincronização privada** e informe a origem HTTPS do servidor.
2. Selecione **CA privada → Importar certificado CA**. O seletor serve para ler
   um único certificado X.509 PEM ou DER de até 64 KiB. A importação copia o
   certificado e dispensa manter acesso ao documento original.
3. Compare o nome, a origem HTTPS e o SHA-256. Marque a confirmação somente se
   a impressão digital for idêntica à obtida da fonte confiável.
4. Toque em **Testar conexão**. O teste abre HTTPS sem token nem convite.
   A verificação inclui cadeia, validade, SAN e finalidade de servidor.
5. Informe o convite e escolha publicar em servidor vazio ou entrar em conjunto
   existente. O pareamento verifica TLS novamente antes de enviar o convite.

A CA provisória fica em `noBackupFilesDir`. Após o pareamento, a configuração
com a CA copiada fica no perfil cifrado com a chave já mantida no Android
Keystore. CAs, URL e credenciais ficam fora do backup financeiro Keevo e do backup
Android. A configuração global do app inclui somente CAs do sistema e proíbe HTTP.
A conexão de sincronização usa o DNS e os sockets da rede selecionada, TLS 1.2/1.3,
validação de SAN do OkHttp e verificação de cadeia da plataforma. Redirecionamentos
estão desabilitados e cada cliente tem seu próprio contexto e pool de conexões.

## Alterar CA ou destino

Para trocar de CA no mesmo endereço, importe e confirme a nova impressão digital,
teste a conexão e aplique a confiança testada. Remover uma CA prepara a volta à
confiança padrão e passa pelo mesmo teste e confirmação. A verificação e gravação
ocorrem antes de liberar os envios. O pareamento, o cursor e a outbox são mantidos.
Se a CA estiver incorreta, o teste falha e a configuração anterior continua ativa.

Para usar outro endereço, encerre o pareamento explicitamente antes de entrar no
novo conjunto. Desvincular conserva o histórico local, mas encerra o cursor e a
fila daquele perfil, como a confirmação na tela informa. Termine os envios do
perfil original antes de desvincular se precisar publicá-los no servidor antigo.
A CA e as credenciais do perfil antigo não são enviadas ao novo destino.

## APK de desenvolvimento

O build debug usa `app.keevo.dev`, nome **Keevo Dev** e assinatura de debug. O
Android mantém os dados, o banco e o Keystore em um espaço distinto do Keevo
estável. Para compilar localmente com JDK 17:

```sh
./android/gradlew -p android :app:assembleDebug
```

A versão oficial continua instalável no mesmo aparelho. Para validar em aparelho
físico, use um conjunto de sincronização e dados de teste.

Referências: [seletor de documentos Android](https://developer.android.com/guide/topics/providers/document-provider) e [configuração de segurança de rede](https://developer.android.com/privacy-and-security/security-config).

## Validação desta etapa

Os testes Android/JVM realizaram handshakes de verdade em loopback com duas CAs
sintéticas criadas durante a execução. Verificaram SAN por DNS e IP, isolamento
entre CAs, validade da folha, finalidade de servidor, ausência de SAN, bloqueio
de HTTP e redirecionamentos, e rejeição de arquivos inválidos ou excessivos.
As conexões de teste não alteraram o contexto SSL, socket factory ou verificador
globais. Os testes Room verificaram persistência do rascunho, preservação do lote
pendente e do histórico após falha, e troca da CA no mesmo perfil após verificar
o novo certificado.

Passaram 77 testes de core, 83 Android/JVM/Robolectric e 4 do backend. O lint
registrou zero erros e oito avisos preexistentes. O APK debug foi conferido com
`aapt` e `apksigner`. O pacote `app.keevo.dev` inclui somente as CAs de sistema como
âncoras globais e não inclui certificados importados ou chaves. O mantenedor
confirmou a importação, o primeiro pareamento e o envio inicial com Keevo Dev em
aparelho físico. Veja a [validação da RC oficial](estado.md).
