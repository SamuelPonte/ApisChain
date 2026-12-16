# Interface remota dos nós (RMI)

Proposta da #10, para combinar com a #11. Segue o `RemoteNodeInterface` do `Distributed_2025` (`blockchain02_transaction` e `blockchain03_miner`) do professor.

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

## A acrescentar na #11 (proposta)

| Método | O que faz |
|---|---|
| `String vote(Block block)` | o validador verifica o bloco (íntegro, proponente da vez, assinatura do proponente, transações válidas) e devolve a sua assinatura do hash, ou `null` se recusar |
| `void addBlock(Block block)` | se já o tem, não faz nada; verifica o quórum (`countSignatures`), acrescenta-o à cadeia, tira as suas transações das pendentes e envia-o a todos os nós |
| `BlockChain getBlockChain()` | cópia da cadeia, para um nó que arranca ou volta a ligar-se se sincronizar (e verificar tudo a partir da génese) |

## Notas para a #11 e a #12

- Os métodos do nó não são `synchronized`: o A chama o B e o B chama o A de volta noutra thread, e com `synchronized` o A ficava à espera de si próprio. Usam-se coleções concorrentes, como o professor.
- O nó verifica as assinaturas com a cadeia que recebe no construtor. Uma transação de um apicultor só é aceite depois de o seu registo estar num bloco (antes disso a cadeia não tem a chave dele).
- A génese tem de ser a mesma em todos os nós. Proposta no `CONTEXTO.md` (secção "Génese comum"): a DGAV cria o bloco 0 uma vez, cada nó conhece o hash dele à partida e só aceita uma cadeia recebida por `getBlockChain()` se o bloco 0 tiver esse hash e todos os blocos tiverem o quórum de assinaturas. Para já, os processos de teste (`apischain.test.NoRede`) partilham a pasta `data/` no mesmo computador.
