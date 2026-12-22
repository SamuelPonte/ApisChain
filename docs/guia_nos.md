# Guia: arrancar os nós da ApisChain (#12)

Cada interveniente corre o seu programa, com o seu nó. Os dados ficam na pasta `data/`, ao lado de onde se corre o programa:

- `data/rede/keys`: chaves de todos os intervenientes (`.id`, `.pub` e `.priv`);
- `data/rede/genesis.hash`: o hash do bloco 0, que todos os nós têm de conhecer;
- `data/<nome>/`: a cadeia (`blockchain.bc`) e as credenciais completas (`offchain.dat`) de cada nó.

Palavra-passe das autoridades na demonstração: `abelha2026`.

## Num computador

Compilar no NetBeans (Clean and Build) e abrir um terminal na pasta do projeto. Cada janela é um terminal:

```
java -jar dist/ApisChain.jar
```

1. **Génese (uma só vez).** Na primeira janela, separador Génese, carregar em Criar génese.
2. **DGAV.** Separador Entrar: nome `DGAV`, porta `20101`, "Ligar a" vazio. A barra de baixo mostra o endereço deste computador, por exemplo `//192.168.1.72:20101/apischain`.
3. **Laboratório e DOP.** Uma janela cada: nome `Laboratorio` (porta `20102`) e `Certificador-DOP` (porta `20103`), "Ligar a" com o endereço da DGAV.
4. **Apicultor.** Numa janela nova, separador Criar chaves (por exemplo `joao`). Depois, na janela da DGAV, emitir `REGISTO_APICULTOR` com titular `joao` e `REGISTO_APIARIO` com titular `joao`. Na janela do apicultor, entrar como `joao` (porta `20104`, ligar à DGAV) e emitir o `LOTE` com titular `APIARIO-0001`. O id do lote aparece na barra de baixo e leva o início do DID do apicultor, por exemplo `LOTE-AD1xOD-0001` (assim dois apicultores nunca geram o mesmo id).
5. **Análise e certificado.** No Laboratório, `ANALISE_LOTE` com titular igual ao id do lote; no DOP, `CERTIFICADO_ORIGEM` com o mesmo titular.
6. **Consumidor.** Numa janela nova, porta `20105`, "Ligar a" com o endereço de qualquer nó, botão Consumidor. Separador Verificar: o id do lote. O resultado é AUTÊNTICO, NÃO CONFIAR (alguma credencial falsa, alterada ou revogada) ou NÃO FOI POSSÍVEL VERIFICAR (o nó de um emissor está desligado e mais nenhum nó tem essa credencial).

Emitir não espera pelo bloco: a barra de baixo diz "pendente" e, quando o bloco chega (menos de um segundo), "confirmada no bloco #n". O separador Blockchain de todas as janelas atualiza-se sozinho.

Para recomeçar: fechar as janelas e apagar a pasta `data/`.

## Em dois computadores

1. Os dois computadores na mesma rede, e a firewall a deixar passar as portas usadas (por exemplo `20101` a `20110`).
2. No computador A, criar a génese e arrancar a DGAV (passos 1 e 2).
3. Copiar do A para o B, para a mesma pasta `data/rede/`: o `genesis.hash` e, das chaves, o `.id` e o `.pub` de todos (são públicos). Cada autoridade ou apicultor que corra no B precisa também do seu `.priv`. Num sistema real, cada um criava a sua chave no seu computador e só o `.id` e o `.pub` iam para os outros.
4. No B, "Ligar a" com o endereço do A (o IP do A, não `localhost`).

Se o computador tiver mais do que uma rede (por exemplo, com VPN), o endereço que o nó anuncia vem do `InetAddress.getLocalHost()` e pode não ser o que o outro computador vê. Nesse caso, desligar a VPN.

## Sem janelas

- `apischain.test.TesteServicoRede`: o percurso completo com cinco nós no mesmo programa (critérios de aceitação da #12).
- `apischain.test.NoConsenso`: um nó de consola por autoridade (#11).
