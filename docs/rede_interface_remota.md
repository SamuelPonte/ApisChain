# Interface remota dos nós (RMI)

Métodos da #10 (rede) e da #11 (consenso). Segue o `RemoteNodeInterface` do `Distributed_2025` (`blockchain02_transaction` e `blockchain03_miner`) do professor.

Cada nó é um `RemoteNodeObject` publicado em `//host:porta/apischain` (`RMI.startRemoteObject`). Para ligar a outro nó: `RMI.getRemote("//host:porta/apischain")` e `addNode` com a referência obtida.

## Já feitos (#10)

| Método | O que faz |
|---|---|
| `String getAdress()` | endereço deste nó |
| `void addNode(RemoteNodeInterface node)` | se não o conhece (e não é ele próprio): guarda-o, recebe as transações pendentes dele, dá-se a conhecer a ele e dá-o a conhecer a todos os outros |
| `List<RemoteNodeInterface> getNetwork()` | nós que conhece |
| `void addTransaction(Transaction tx)` | se já a conhece, não faz nada; recusa se não estiver assinada ou se a assinatura não verificar com a chave do autor que está na cadeia; senão guarda-a nas pendentes e envia-a a todos os nós |
| `List<Transaction> getTransactions()` | transações pendentes, pela ordem de chegada |

Um nó que dá `RemoteException` sai da lista e a propagação continua para os outros.

## Consenso (#11)

| Método | O que faz |
|---|---|
| `Vote vote(Block block)` | a autoridade verifica o bloco (encaixa na cadeia, íntegro, assinado por uma autoridade, transações válidas), guarda-o e devolve o seu voto, ou `null` se recusar. Só assina um bloco por índice. Um nó que não é autoridade devolve `null` |
| `void addBlock(Block block)` | se já o tem, não faz nada; verifica-o como no `vote` e ainda o quórum (`countSignatures`), acrescenta-o à cadeia, tira as suas transações das pendentes e envia-o a todos os nós. Se o nó estiver atrasado, pede primeiro a cadeia aos outros |
| `BlockChain getBlockChain()` | a cadeia, para um nó que arranca ou volta a ligar-se se sincronizar (e verificar tudo a partir da génese) |

Como se arranca um nó (exemplo completo em `apischain.test.NoConsenso`):

1. `new ProofOfAuthority(ficheiro, hashDoBloco0)` e, se for uma autoridade, `addAuthorityKey` só com a sua chave;
2. `new RemoteNodeObject(porta, poa, listener)` e `RMI.startRemoteObject`;
3. `node.connect("//host:porta/apischain")`: recebe e verifica a cadeia e só depois entra na rede. Usar este e não o `addNode` sozinho, que não pede a cadeia;
4. nas autoridades, `node.startConsensus(RemoteNodeObject.TIMEOUT)`.

O `NodeListener` tem mais um aviso, `onBlock(Block)`, quando entra um bloco.

## Serviço sobre a rede (#12)

| Método | O que faz |
|---|---|
| `int getChainSize()` | número de blocos deste nó. O `connect` e o `sync` usam-no para só pedirem a cadeia toda (`getBlockChain`) quando a do outro nó é maior |
| `Credential getCredential(String id)` | a credencial completa que este nó guarda fora da cadeia (a do emissor), ou `null`. Só lotes, análises e certificados: os registos têm dados pessoais. Quem a pede só a aceita se o hash for o que está na cadeia e a assinatura for do emissor, por isso não precisa de confiar neste nó |

A aplicação (`LoginFrame` e `ApisChainGUI`) arranca um nó por interveniente através do `ApisChain` em modo rede, como no exemplo acima. O `ApisChain` é o `NodeListener` do nó e passa os avisos à janela. Também instala o `TimeoutSocketFactory` nos nós que não votam.

## Notas

- Os métodos do nó não são `synchronized`: o A chama o B e o B chama o A de volta noutra thread, e com `synchronized` o A ficava à espera de si próprio. Usam-se coleções concorrentes, como o professor.
- O nó verifica as assinaturas com a cadeia que recebe no construtor. Uma transação de um apicultor só é aceite depois de o seu registo estar num bloco (antes disso a cadeia não tem a chave dele).
- Uma transação que as regras recusam fica nas pendentes e nunca entra num bloco. Para avisar logo quem a emite, chamar `ApisChainServices.validate` antes de a enviar (#12).
- A génese tem de ser a mesma em todos os nós. Proposta no `CONTEXTO.md` (secção "Génese comum"): a DGAV cria o bloco 0 uma vez, cada nó conhece o hash dele à partida e só aceita uma cadeia recebida por `getBlockChain()` se o bloco 0 tiver esse hash e todos os blocos tiverem o quórum de assinaturas. Feito na #12: a DGAV cria a génese no separador Génese e o hash fica em `data/rede/genesis.hash`.
