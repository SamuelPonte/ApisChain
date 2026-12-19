//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.consensus;

import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.core.Vote;
import apischain.service.ApisChainServices;
import apischain.transactions.Authority;
import apischain.transactions.GenesisTx;
import apischain.transactions.Transaction;
import apischain.utils.SecurityUtils;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * Consenso Proof of Authority (PoA) com votação. Faz o papel do MinerPOW das
 * aulas: decide como um bloco novo entra na cadeia.
 *
 * Só as autoridades declaradas no bloco de génese (DGAV, Laboratório e DOP)
 * podem propor blocos e votar:
 * 1. o proponente roda: o bloco n é proposto pela autoridade n módulo 3; na
 *    rede, se ela não responder, passa a vez à seguinte: a tentativa k é da
 *    autoridade (n + k) módulo 3;
 * 2. o proponente verifica as transações (regras), junta as aceites num bloco
 *    (com a raiz de Merkle delas) e assina o hash;
 * 3. as outras autoridades verificam o bloco e votam (assinam o hash);
 * 4. o bloco entra quando tem assinaturas de quorum() autoridades diferentes
 *    (2 em 3; a do proponente conta como uma).
 *
 * Pressuposto: as autoridades não mentem de propósito (não há nós bizantinos).
 * Para tolerar uma autoridade desonesta seria preciso PBFT, com pelo menos 4.
 *
 * Há dois modos de usar:
 * - local (Fase 2 e testes): as chaves das três autoridades estão em keys e o
 *   addTransactions faz tudo de uma vez;
 * - em rede (#11): cada nó tem o seu ProofOfAuthority, só com a sua chave (ou
 *   nenhuma). O nó (RemoteNodeObject) usa createBlock, vote, addBlock e sync.
 *   Aqui nunca se chama outro nó: os métodos são synchronized e uma chamada
 *   remota com a cadeia bloqueada podia deixar dois nós à espera um do outro.
 *
 * Para nunca entrarem dois blocos diferentes com o mesmo índice, cada autoridade
 * assina no máximo um bloco por índice (signedBlock). Como são precisas 2
 * assinaturas em 3, dois blocos diferentes não podem ter ambos o quórum.
 */
public class ProofOfAuthority {

    private final BlockChain chain;                                // a cadeia
    private final String fileName;                                 // ficheiro da cadeia (null: só em memória)
    private final String genesisHash;                              // hash conhecido do bloco 0 (null: modo local)
    private final HashMap<String, PrivateKey> keys = new HashMap<>(); // chave de cada autoridade (DID)
    private Block signedBlock;                                     // último bloco que este nó assinou na rede

    /**
     * Carrega a cadeia do ficheiro, se já existir (modo local: confia no bloco 0
     * que lá estiver).
     *
     * @param fileName ficheiro da cadeia, por exemplo data/blockchain.bc
     * @throws Exception se o ficheiro existir mas não se conseguir ler ou a cadeia não for válida
     */
    public ProofOfAuthority(String fileName) throws Exception {
        this(fileName, null);
    }

    /**
     * Carrega a cadeia do ficheiro, se já existir, e verifica-a toda.
     *
     * @param fileName ficheiro da cadeia
     * @param genesisHash hash do bloco 0, conhecido à partida por todos os nós
     * @throws Exception se o ficheiro existir mas não se conseguir ler ou a cadeia não for válida
     */
    public ProofOfAuthority(String fileName, String genesisHash) throws Exception {
        this.chain = new BlockChain();
        this.fileName = fileName;
        this.genesisHash = genesisHash;
        // 1. a cadeia: o ficheiro pode ter sido alterado, por isso verifica-se como se viesse da rede
        if (new File(fileName).exists()) {
            chain.load(fileName);
            verifyChain(chain, genesisHash != null ? genesisHash : chain.get(0).getCurrentHash());
        }
        // 2. o último bloco que este nó assinou: ao reiniciar não pode assinar outro com o mesmo índice
        if (new File(fileName + ".signed").exists()) {
            try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(fileName + ".signed"))) {
                signedBlock = (Block) in.readObject();
            }
        }
    }

    /**
     * Consenso sobre uma cadeia que já existe, sem ficheiro (um nó que só
     * acompanha a cadeia, sem propor nem votar).
     *
     * @param chain cadeia, já com a génese
     */
    public ProofOfAuthority(BlockChain chain) {
        this.chain = chain;
        this.fileName = null;
        this.genesisHash = null;
    }

    /**
     * Junta a chave privada de uma autoridade, para ela poder propor e votar.
     *
     * @param did DID da autoridade
     * @param key chave privada
     */
    public void addAuthorityKey(String did, PrivateKey key) {
        keys.put(did, key);
    }

    /**
     * Número mínimo de assinaturas diferentes: maioria das autoridades (2 em 3).
     *
     * @param authorities número de autoridades
     * @return quórum
     */
    public static int quorum(int authorities) {
        return authorities / 2 + 1;
    }

    /**
     * Acrescenta uma transação à cadeia, num bloco novo só com ela.
     *
     * @param tx transação assinada pelo autor
     * @return o bloco que entrou
     * @throws Exception se as regras recusarem a transação ou não houver quórum
     */
    public synchronized Block addTransaction(Transaction tx) throws Exception {
        List<Transaction> txs = new ArrayList<>();
        txs.add(tx);
        return addTransactions(txs);
    }

    /**
     * Junta várias transações num bloco novo e acrescenta-o à cadeia pelo
     * consenso. As transações que as regras recusarem ficam de fora; as outras
     * entram no bloco, pela ordem da lista.
     *
     * @param txs transações assinadas pelos autores
     * @return o bloco que entrou (com as transações aceites)
     * @throws Exception se as regras recusarem todas as transações ou não houver quórum
     */
    public synchronized Block addTransactions(List<Transaction> txs) throws Exception {
        if (txs.isEmpty()) {
            throw new Exception("Não há transações para o bloco");
        }
        // 1. as autoridades: da génese que está na cadeia, ou da própria transação de génese
        List<Authority> authorities;
        if (txs.get(0) instanceof GenesisTx) {
            authorities = ((GenesisTx) txs.get(0)).getAuthorities();
        } else {
            authorities = ApisChainServices.getAuthorities(chain);
        }
        // 2. regras dos validadores, transação a transação
        List<String> accepted = acceptedTransactions(txs);
        // 3. o proponente da vez cria o bloco com as transações aceites e assina o hash
        String proposer = authorities.get(chain.getSize() % authorities.size()).getDid();
        if (!keys.containsKey(proposer)) {
            throw new Exception("A chave do proponente " + proposer + " não está neste computador");
        }
        Block block = new Block(chain.getSize(), chain.getLastBlockHash(), accepted, proposer);
        block.setSignature(SecurityUtils.sign(block.getCurrentHash(), keys.get(proposer)));
        // 4. as outras autoridades verificam o bloco (íntegro e assinado pelo proponente) e votam
        boolean blockOk = block.isValid() && countSignatures(block, authorities) == 1;
        for (Authority a : authorities) {
            PrivateKey key = keys.get(a.getDid());
            if (blockOk && key != null && !a.getDid().equals(proposer)) {
                block.addVote(new Vote(a.getDid(), SecurityUtils.sign(block.getCurrentHash(), key)));
            }
        }
        // 5. sem quórum o bloco não entra
        int signatures = countSignatures(block, authorities);
        if (signatures < quorum(authorities.size())) {
            throw new Exception("Sem quórum: " + signatures + " assinaturas, são precisas "
                    + quorum(authorities.size()));
        }
        // 6. acrescentar à cadeia e gravar
        if (!chain.add(block)) {
            throw new Exception("A cadeia recusou o bloco #" + block.getIndex());
        }
        saveChain();
        return block;
    }

    /**
     * Escolhe as transações que podem ir para o próximo bloco. Cada uma é
     * verificada contra a cadeia MAIS as que já foram aceites (assim duas
     * credenciais com o mesmo id no mesmo bloco não passam).
     *
     * @param txs transações candidatas
     * @return transações aceites, em Base64 e pela ordem da lista
     * @throws Exception com a razão da primeira recusa, se nenhuma for aceite
     */
    private List<String> acceptedTransactions(List<Transaction> txs) throws Exception {
        List<String> accepted = new ArrayList<>();
        String firstError = "Não há transações para o bloco";
        boolean refused = false;
        for (Transaction tx : txs) {
            try {
                ApisChainServices.validate(tx, chainWith(chain, accepted));
                accepted.add(tx.toBase64());
            } catch (Exception e) {
                if (!refused) {
                    firstError = e.getMessage();
                    refused = true;
                }
            }
        }
        if (accepted.isEmpty()) {
            throw new Exception(firstError);
        }
        return accepted;
    }

    /**
     * Cópia de uma cadeia com mais um bloco provisório (sem assinaturas) com as
     * transações já aceites, só para verificar as regras da transação seguinte.
     *
     * @param chain cadeia
     * @param accepted transações já aceites para o bloco, em Base64
     * @return cadeia provisória (a cadeia verdadeira não muda)
     */
    private static BlockChain chainWith(BlockChain chain, List<String> accepted) {
        BlockChain temp = new BlockChain();
        for (Block b : chain.getChain()) {
            temp.add(b);
        }
        if (!accepted.isEmpty()) {
            temp.add(new Block(chain.getSize(), chain.getLastBlockHash(), accepted, ""));
        }
        return temp;
    }

    /**
     * Conta as assinaturas de autoridades DIFERENTES num bloco: a do proponente
     * mais os votos. Assinaturas falsas, repetidas ou de quem não é autoridade
     * não contam.
     *
     * @param block bloco
     * @param authorities autoridades da rede
     * @return número de assinaturas válidas
     */
    public static int countSignatures(Block block, List<Authority> authorities) {
        HashSet<String> signers = new HashSet<>();
        for (Authority a : authorities) {
            try {
                // 1. a autoridade é o proponente e assinou o bloco?
                if (a.getDid().equals(block.getValidator())
                        && SecurityUtils.verify(block.getCurrentHash(), block.getSignature(),
                                SecurityUtils.publicKeyFromBase64(a.getPublicKey()))) {
                    signers.add(a.getDid());
                }
                // 2. a autoridade votou no bloco? (o HashSet ignora votos repetidos)
                for (Vote v : block.getVotes()) {
                    if (a.getDid().equals(v.getValidator())
                            && SecurityUtils.verify(block.getCurrentHash(), v.getSignature(),
                                    SecurityUtils.publicKeyFromBase64(a.getPublicKey()))) {
                        signers.add(a.getDid());
                    }
                }
            } catch (Exception e) {
                // chave pública mal formada: a assinatura não conta
            }
        }
        return signers.size();
    }

    //::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::
    //::  CONSENSO EM REDE (#11): cada nó só com a sua chave                 ::
    //::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::

    /**
     * Cria o bloco 0, uma só vez e num só nó (a DGAV). Não passa pela votação:
     * os outros nós aceitam-no por já conhecerem o hash dele à partida.
     *
     * @param tx génese assinada pelo autor, cuja chave tem de estar neste nó
     * @return o bloco 0 (o seu hash é o que se dá a conhecer aos outros nós)
     * @throws Exception se a cadeia já tiver génese ou a transação não for válida
     */
    public synchronized Block createGenesis(GenesisTx tx) throws Exception {
        ApisChainServices.validate(tx, chain);
        PrivateKey key = keys.get(tx.getAuthor());
        if (key == null) {
            throw new Exception("A chave de " + tx.getAuthor() + " não está neste computador");
        }
        List<String> data = new ArrayList<>();
        data.add(tx.toBase64());
        Block block = new Block(0, chain.getLastBlockHash(), data, tx.getAuthor());
        block.setSignature(SecurityUtils.sign(block.getCurrentHash(), key));
        chain.add(block);
        saveChain();
        return block;
    }

    /**
     * Em que tentativa é que este nó propõe o próximo bloco? A tentativa k do
     * bloco n é da autoridade (n + k) módulo 3.
     *
     * @return 0 se for a sua vez, 1 ou 2 se só propuser quando os anteriores não
     * responderem, ou -1 se este nó não for uma autoridade
     * @throws Exception se a génese não se conseguir ler
     */
    public synchronized int getAttempt() throws Exception {
        List<Authority> authorities = ApisChainServices.getAuthorities(chain);
        for (int k = 0; k < authorities.size(); k++) {
            int turn = (chain.getSize() + k) % authorities.size();
            if (keys.containsKey(authorities.get(turn).getDid())) {
                return k;
            }
        }
        return -1;
    }

    /**
     * Há trabalho para o próximo bloco? (um bloco assinado que ainda não entrou,
     * ou uma transação pendente que as regras aceitam)
     *
     * @param pending transações pendentes
     * @return true se houver
     */
    public synchronized boolean hasWork(List<Transaction> pending) {
        if (getSignedBlock() != null) {
            return true;
        }
        for (Transaction tx : pending) {
            try {
                ApisChainServices.validate(tx, chain);
                return true;
            } catch (Exception e) {
                // recusada pelas regras: não conta, ver a seguinte
            }
        }
        return false;
    }

    /**
     * O bloco que este nó já assinou para o PRÓXIMO índice da cadeia.
     *
     * @return bloco, ou null se ainda não assinou nenhum com esse índice
     */
    public synchronized Block getSignedBlock() {
        if (signedBlock != null && signedBlock.getIndex() == chain.getSize()) {
            return signedBlock;
        }
        return null;
    }

    /**
     * O proponente cria o próximo bloco com as transações pendentes que as
     * regras aceitam, e assina-o.
     *
     * @param pending transações pendentes
     * @return bloco assinado, ainda sem votos
     * @throws Exception se este nó não puder propor ou não houver transações aceites
     */
    public synchronized Block createBlock(List<Transaction> pending) throws Exception {
        // 1. este nó é uma autoridade e ainda não assinou nenhum bloco com este índice
        String me = getAuthorityDid();
        if (me == null) {
            throw new Exception("Este nó não é uma autoridade: não pode propor blocos");
        }
        if (getSignedBlock() != null) {
            throw new Exception("Este nó já assinou um bloco com o índice " + chain.getSize());
        }
        // 2. criar o bloco e assiná-lo
        Block block = new Block(chain.getSize(), chain.getLastBlockHash(), acceptedTransactions(pending), me);
        block.setSignature(SecurityUtils.sign(block.getCurrentHash(), keys.get(me)));
        // 3. guardá-lo ANTES de o enviar, para não assinar outro com este índice
        saveSigned(block);
        return block;
    }

    /**
     * Uma autoridade verifica o bloco proposto por outra e vota (assina o hash).
     * Guarda o bloco: se o proponente se desligar, este nó pode acabá-lo.
     *
     * @param block bloco proposto, assinado pelo proponente
     * @return voto, ou null se este nó não for uma autoridade
     * @throws Exception com a razão, se o bloco for recusado
     */
    public synchronized Vote vote(Block block) throws Exception {
        // 1. só as autoridades votam
        String me = getAuthorityDid();
        if (me == null) {
            return null;
        }
        // 2. no máximo uma assinatura por índice; se for o MESMO bloco outra vez, repete o voto
        Block signed = getSignedBlock();
        if (signed != null && signed.getIndex() == block.getIndex()) {
            for (Vote v : signed.getVotes()) {
                if (signed.getCurrentHash().equals(block.getCurrentHash()) && v.getValidator().equals(me)) {
                    return v;
                }
            }
            throw new Exception("Este nó já assinou outro bloco com o índice " + block.getIndex());
        }
        // 3. o bloco está certo?
        verifyBlock(block, chain);
        // 4. votar e guardar o bloco com o voto ANTES de responder
        Vote vote = new Vote(me, SecurityUtils.sign(block.getCurrentHash(), keys.get(me)));
        block.addVote(vote);
        saveSigned(block);
        return vote;
    }

    /**
     * Acrescenta um bloco já votado à cadeia deste nó, depois de o verificar.
     *
     * @param block bloco com as assinaturas
     * @return true se entrou agora, false se a cadeia já o tinha
     * @throws Exception com a razão, se o bloco for recusado
     */
    public synchronized boolean addBlock(Block block) throws Exception {
        // 1. já o tem? (o proponente e quem votou podem enviar o mesmo bloco)
        if (block.getIndex() >= 0 && block.getIndex() < chain.getSize()) {
            if (!chain.get(block.getIndex()).getCurrentHash().equals(block.getCurrentHash())) {
                throw new Exception("A cadeia já tem outro bloco #" + block.getIndex());
            }
            return false;
        }
        // 2. o bloco está certo e tem quórum?
        verifyBlock(block, chain);
        verifyQuorum(block, chain);
        // 3. acrescentar e gravar
        if (!chain.add(block)) {
            throw new Exception("A cadeia recusou o bloco #" + block.getIndex());
        }
        saveChain();
        return true;
    }

    /**
     * Acrescenta os blocos que faltam, a partir da cadeia de outro nó. A cadeia
     * recebida é toda verificada antes de se aceitar o primeiro bloco.
     *
     * @param received cadeia de outro nó
     * @return blocos acrescentados (nenhum se a recebida não for maior)
     * @throws Exception com a razão, se a cadeia for recusada (esta não muda)
     */
    public synchronized List<Block> sync(BlockChain received) throws Exception {
        List<Block> added = new ArrayList<>();
        // 1. só interessa uma cadeia maior do que a deste nó
        if (received.getSize() <= chain.getSize()) {
            return added;
        }
        // 2. começa na génese conhecida e todos os blocos estão certos e votados?
        String genesis = chain.getSize() > 0 ? chain.get(0).getCurrentHash() : genesisHash;
        if (genesis == null) {
            throw new Exception("Este nó não conhece o hash do bloco 0");
        }
        verifyChain(received, genesis);
        // 3. acrescentar os que faltam (o primeiro tem de encaixar no último deste nó)
        for (int i = chain.getSize(); i < received.getSize(); i++) {
            if (!chain.add(received.get(i))) {
                throw new Exception("A cadeia recebida não continua a deste nó");
            }
            added.add(received.get(i));
        }
        saveChain();
        return added;
    }

    /**
     * O bloco já tem assinaturas suficientes para entrar?
     *
     * @param block bloco
     * @return true se tiver quórum
     * @throws Exception se a génese não se conseguir ler
     */
    public synchronized boolean hasQuorum(Block block) throws Exception {
        List<Authority> authorities = ApisChainServices.getAuthorities(chain);
        return countSignatures(block, authorities) >= quorum(authorities.size());
    }

    /**
     * Recusa um bloco sem assinaturas suficientes.
     *
     * @param block bloco
     * @param chain cadeia (de onde vêm as autoridades)
     * @throws Exception se não tiver quórum
     */
    private static void verifyQuorum(Block block, BlockChain chain) throws Exception {
        List<Authority> authorities = ApisChainServices.getAuthorities(chain);
        int signatures = countSignatures(block, authorities);
        if (signatures < quorum(authorities.size())) {
            throw new Exception("Bloco #" + block.getIndex() + " sem quórum: " + signatures
                    + " assinaturas, são precisas " + quorum(authorities.size()));
        }
    }

    /**
     * Verifica um bloco proposto (tudo menos o número de votos).
     *
     * @param block bloco
     * @param chain cadeia onde ele vai entrar
     * @throws Exception com a razão, se não estiver certo
     */
    private static void verifyBlock(Block block, BlockChain chain) throws Exception {
        // 1. encaixa no fim da cadeia e está íntegro
        if (block.getIndex() != chain.getSize() || !block.getPreviousHash().equals(chain.getLastBlockHash())) {
            throw new Exception("O bloco #" + block.getIndex() + " não encaixa no fim da cadeia");
        }
        if (!block.isValid()) {
            throw new Exception("O bloco #" + block.getIndex() + " foi alterado");
        }
        // 2. foi proposto e assinado por UMA autoridade. Não tem de ser a da vez, porque quem
        //    recebe não sabe se houve tempo limite. É preciso verificar à parte: o
        //    countSignatures também chega ao quórum só com os votos
        boolean signedByProposer = false;
        for (Authority a : ApisChainServices.getAuthorities(chain)) {
            if (a.getDid().equals(block.getValidator())) {
                signedByProposer = SecurityUtils.verify(block.getCurrentHash(), block.getSignature(),
                        SecurityUtils.publicKeyFromBase64(a.getPublicKey()));
            }
        }
        if (!signedByProposer) {
            throw new Exception("O bloco #" + block.getIndex() + " não está assinado por uma autoridade");
        }
        // 3. tem transações e todas cumprem as regras, cada uma a contar com as anteriores do bloco
        if (block.getTransactions().isEmpty()) {
            throw new Exception("O bloco #" + block.getIndex() + " não tem transações");
        }
        List<String> previous = new ArrayList<>();
        for (String data : block.getTransactions()) {
            ApisChainServices.validate(Transaction.fromBase64(data), chainWith(chain, previous));
            previous.add(data);
        }
    }

    /**
     * Verifica uma cadeia inteira, vinda da rede ou do disco.
     *
     * @param received cadeia
     * @param genesisHash hash que o bloco 0 tem de ter
     * @throws Exception com a razão, se não for de confiança
     */
    public static void verifyChain(BlockChain received, String genesisHash) throws Exception {
        // 1. começa no bloco 0 que todos conhecem
        if (received.getSize() == 0 || !received.get(0).getCurrentHash().equals(genesisHash)) {
            throw new Exception("A cadeia não começa no bloco de génese conhecido");
        }
        // 2. refazer a cadeia do início, a verificar cada bloco contra os anteriores
        BlockChain verified = new BlockChain();
        for (Block block : received.getChain()) {
            if (verified.getSize() == 0) {
                // o bloco 0 não tem votos; o add verifica o isValid(), porque o hash é um campo
                // guardado e continuava igual se alguém trocasse as autoridades lá dentro
                ApisChainServices.validate(Transaction.fromBase64(block.getTransactions().get(0)), verified);
            } else {
                verifyBlock(block, verified);
                verifyQuorum(block, verified);
            }
            if (!verified.add(block)) {
                throw new Exception("O bloco #" + verified.getSize() + " foi alterado ou não encaixa na cadeia");
            }
        }
    }

    /**
     * DID da autoridade deste nó.
     *
     * @return DID, ou null se este nó não tiver a chave de nenhuma autoridade
     */
    private String getAuthorityDid() throws Exception {
        for (Authority a : ApisChainServices.getAuthorities(chain)) {
            if (keys.containsKey(a.getDid())) {
                return a.getDid();
            }
        }
        return null;
    }

    /**
     * Guarda o bloco que este nó assinou, também no disco.
     */
    private void saveSigned(Block block) throws Exception {
        if (fileName != null) {
            try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(fileName + ".signed"))) {
                out.writeObject(block);
            }
        }
        signedBlock = block;
    }

    /**
     * Grava a cadeia, se tiver ficheiro.
     */
    private void saveChain() throws Exception {
        if (fileName != null) {
            chain.save(fileName);
        }
    }

    public BlockChain getChain() {
        return chain;
    }
}
