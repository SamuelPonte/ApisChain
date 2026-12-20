//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em RemoteNodeObject do Distributed_2025                       ::://
//::  (blockchain02_transaction, Prof. António Manso)                       ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.network;

import apischain.consensus.ProofOfAuthority;
import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.core.Vote;
import apischain.identity.Credential;
import apischain.identity.CredentialType;
import apischain.identity.OffChainStore;
import apischain.service.ApisChainServices;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Nó da rede P2P da ApisChain: um objeto remoto RMI que conhece os outros nós
 * e propaga as transações por todos.
 *
 * A rede só transporta. Quem decide que transações entram num bloco é o
 * consenso (#11), com as regras de ApisChainServices.validate. Mas a rede não
 * é de confiança: uma transação só é guardada e reenviada se a assinatura
 * verificar com a chave do autor que está na cadeia deste nó.
 *
 * Diferenças face ao RemoteNodeObject do professor:
 * 1. a rede é um mapa endereço → nó: assim sabe-se o endereço de um nó que
 *    deixou de responder, e o próprio nó nunca entra na sua lista;
 * 2. um nó que dá RemoteException sai da lista e não interrompe a propagação
 *    para os outros (elimina nós inativos);
 * 3. as transações são objetos Transaction assinados; antes de guardar uma,
 *    verifica-se a assinatura com a chave do autor que está na cadeia;
 * 4. "já conheço?" e "guardar" são uma só operação (Set.add devolve false se
 *    já lá estava): duas chamadas ao mesmo tempo não guardam a mesma
 *    transação duas vezes. Só se marca depois de a assinatura verificar, para
 *    uma recusada poder ser aceite mais tarde;
 * 5. os métodos NÃO são synchronized: o A chama o B, que chama o A de volta
 *    noutra thread; com synchronized o A ficava à espera de si próprio
 *    (deadlock). Por isso usam-se coleções concorrentes, como o professor.
 *
 * Consenso (#11): as decisões são do ProofOfAuthority deste nó; aqui só se
 * fala com os outros nós (pedir votos, enviar blocos e pedir a cadeia). Nas
 * autoridades, uma thread (startConsensus) vê se há um bloco para propor.
 */
public class RemoteNodeObject extends UnicastRemoteObject implements RemoteNodeInterface {

    // nome com que o objeto é publicado no registo RMI
    public static final String REMOTE_OBJECT_NAME = "apischain";

    private final String address;                                              // //host:porta/apischain
    private final BlockChain chain;                                            // cadeia deste nó (para verificar assinaturas)
    private final ProofOfAuthority poa;                                        // consenso deste nó (dono da cadeia)
    private final NodeListener listener;                                       // avisos para a interface (pode ser null)
    private final Map<String, RemoteNodeInterface> network = new ConcurrentHashMap<>(); // endereço → nó
    private final List<Transaction> transactions = new CopyOnWriteArrayList<>();          // pendentes, pela ordem de chegada
    private final Set<String> known = ConcurrentHashMap.newKeySet();                       // assinaturas das que já se viram
    private volatile OffChainStore offChain;                                   // credenciais completas deste nó (pode ser null)

    // tempo que se espera pelo proponente antes de passar a vez, em milissegundos
    public static final long TIMEOUT = 5000;
    // de quanto em quanto tempo a thread do consenso vê se há trabalho
    private static final long CHECK_INTERVAL = 200;
    private volatile boolean running;                                          // a thread do consenso está a correr?
    private int workIndex = -1;                                                // índice do bloco em que se está a trabalhar
    private long workStart;                                                    // desde quando

    /**
     * Cria o nó. Depois é preciso publicá-lo com RMI.startRemoteObject.
     *
     * @param port porta onde o nó recebe chamadas
     * @param chain cadeia deste nó, com a génese (de onde vêm as chaves das autoridades)
     * @param listener quem é avisado (a interface), ou null para escrever na consola
     * @throws RemoteException se não for possível exportar o objeto nessa porta
     * @throws UnknownHostException se não se conseguir saber o endereço deste computador
     */
    public RemoteNodeObject(int port, BlockChain chain, NodeListener listener)
            throws RemoteException, UnknownHostException {
        this(port, new ProofOfAuthority(chain), listener);
    }

    /**
     * Cria o nó com o seu consenso. Depois é preciso publicá-lo com
     * RMI.startRemoteObject e, se for uma autoridade, chamar startConsensus.
     *
     * @param port porta onde o nó recebe chamadas
     * @param poa consenso deste nó, com a sua cadeia e a sua chave (se for autoridade)
     * @param listener quem é avisado (a interface), ou null para escrever na consola
     * @throws RemoteException se não for possível exportar o objeto nessa porta
     * @throws UnknownHostException se não se conseguir saber o endereço deste computador
     */
    public RemoteNodeObject(int port, ProofOfAuthority poa, NodeListener listener)
            throws RemoteException, UnknownHostException {
        // 1. exportar o objeto nessa porta (é o UnicastRemoteObject que recebe as chamadas)
        super(port);
        // 2. endereço RMI deste nó
        String host = InetAddress.getLocalHost().getHostAddress();
        this.address = RMI.getRemoteName(host, port, REMOTE_OBJECT_NAME);
        this.poa = poa;
        this.chain = poa.getChain();
        this.listener = listener;
        if (listener != null) {
            listener.onStart("Nó " + address + " à escuta");
        } else {
            System.out.println("Nó " + address + " à escuta");
        }
    }

    //::::::::::::::::::::::::: R E D E :::::::::::::::::::::::::

    @Override
    public String getAdress() throws RemoteException {
        return address;
    }

    @Override
    public void addNode(RemoteNodeInterface node) throws RemoteException {
        // 1. o próprio nó não entra na lista; um nó que já conhece também não.
        //    O put devolve a referência antiga: se for a mesma, já se conhecia e pára aqui.
        //    Se for outra, o nó reiniciou no mesmo endereço e fica a nova (com o
        //    putIfAbsent ficava a antiga e ele deixava de receber o que se propaga)
        String nodeAddress = node.getAdress();
        if (nodeAddress.equals(address) || node.equals(network.put(nodeAddress, node))) {
            return;
        }
        // 2. receber as transações pendentes que o nó novo já tem
        for (Transaction tx : node.getTransactions()) {
            addTransaction(tx);
        }
        // 3. o nó novo passa a conhecer este
        node.addNode(this);
        // 4. dar a conhecer o nó novo a todos os outros
        for (Map.Entry<String, RemoteNodeInterface> e : network.entrySet()) {
            try {
                e.getValue().addNode(node);
            } catch (RemoteException ex) {
                removeNode(e.getKey());
            }
        }
        if (listener != null) {
            listener.onConnect(nodeAddress);
        } else {
            System.out.println(address + " ligado a " + nodeAddress);
        }
    }

    @Override
    public List<RemoteNodeInterface> getNetwork() throws RemoteException {
        return new ArrayList<>(network.values());
    }

    /**
     * Endereços dos nós que este nó conhece (para a interface e os testes).
     *
     * @return lista de endereços
     */
    public List<String> getNetworkAddresses() {
        return new ArrayList<>(network.keySet());
    }

    /**
     * Tira da lista um nó que deixou de responder.
     *
     * @param nodeAddress endereço do nó
     */
    private void removeNode(String nodeAddress) {
        if (network.remove(nodeAddress) != null) {
            if (listener != null) {
                listener.onDisconnect(nodeAddress);
            } else {
                System.out.println(address + ": o nó " + nodeAddress + " não responde e saiu da rede");
            }
        }
    }

    //::::::::::::::::::: T R A N S A Ç Õ E S :::::::::::::::::::

    @Override
    public void addTransaction(Transaction tx) throws RemoteException {
        // 1. uma transação por assinar não tem identificação nem autor garantido
        if (tx.getSignature().isEmpty()) {
            refuse(tx, "não está assinada");
            return;
        }
        // 2. a assinatura tem de verificar com a chave do autor que está NA CADEIA.
        //    Verifica-se ANTES de a marcar como conhecida: um nó atrasado, que
        //    ainda não tem o registo do autor, recusa-a agora mas aceita-a quando
        //    ela voltar a chegar depois de o registo estar na sua cadeia.
        if (!isSignatureValid(tx)) {
            refuse(tx, "a assinatura não verifica com a chave do autor que está na cadeia");
            return;
        }
        // 3. se já a conhece, não faz nada (é isto que pára a propagação)
        if (!known.add(tx.getSignature())) {
            return;
        }
        // 4. guardar nas pendentes
        transactions.add(tx);
        // 5. enviar a todos os nós que conhece; os que não respondem saem da lista
        for (Map.Entry<String, RemoteNodeInterface> e : network.entrySet()) {
            try {
                e.getValue().addTransaction(tx);
            } catch (RemoteException ex) {
                removeNode(e.getKey());
            }
        }
        if (listener != null) {
            listener.onTransaction(tx);
        } else {
            System.out.println(address + " recebeu " + tx);
        }
    }

    @Override
    public List<Transaction> getTransactions() throws RemoteException {
        return new ArrayList<>(transactions);
    }

    /**
     * A assinatura da transação verifica com a chave pública do autor que está
     * na cadeia deste nó? (a chave nunca vem na própria transação)
     */
    private boolean isSignatureValid(Transaction tx) {
        try {
            String key = ApisChainServices.getPublicKey(tx.getAuthor(), chain);
            return key != null && tx.isSignatureValid(SecurityUtils.publicKeyFromBase64(key));
        } catch (Exception ex) {
            // cadeia ilegível ou chave mal formada: não se confia
            return false;
        }
    }

    /**
     * Avisa que uma transação foi recusada. Não lança exceção para quem a
     * enviou: um nó honesto que a reencaminhou não deve ser tirado da rede.
     */
    private void refuse(Transaction tx, String reason) {
        Exception ex = new Exception("Transação recusada (" + reason + "): " + tx);
        if (listener != null) {
            listener.onException(ex, "Receber transação");
        } else {
            System.out.println(address + ": " + ex.getMessage());
        }
    }

    //:::::::::::::::::::: C O N S E N S O ::::::::::::::::::::::

    @Override
    public Vote vote(Block block) throws RemoteException {
        try {
            // 1. se este nó está atrasado, pede primeiro os blocos que lhe faltam
            if (block.getIndex() > chain.getSize()) {
                syncWithNetwork();
            }
            // 2. verificar e votar
            return poa.vote(block);
        } catch (Exception ex) {
            warn(ex, "Votar num bloco");
            return null;
        }
    }

    @Override
    public void addBlock(Block block) throws RemoteException {
        try {
            // 1. se este nó está atrasado, pede primeiro os blocos que lhe faltam
            if (block.getIndex() > chain.getSize()) {
                syncWithNetwork();
            }
            // 2. verificar e acrescentar; se já o tem, não faz nada (é isto que pára a propagação)
            if (!poa.addBlock(block)) {
                return;
            }
        } catch (Exception ex) {
            warn(ex, "Receber bloco");
            return;
        }
        // 3. as transações do bloco deixam de estar pendentes
        blockAdded(block);
        // 4. enviar a todos os nós que conhece; os que não respondem saem da lista
        for (Map.Entry<String, RemoteNodeInterface> e : network.entrySet()) {
            try {
                e.getValue().addBlock(block);
            } catch (RemoteException ex) {
                removeNode(e.getKey());
            }
        }
    }

    @Override
    public BlockChain getBlockChain() throws RemoteException {
        // pela rede segue uma cópia (o RMI serializa o que devolve)
        return chain;
    }

    @Override
    public int getChainSize() throws RemoteException {
        return chain.getSize();
    }

    @Override
    public Credential getCredential(String id) throws RemoteException {
        // pela rede segue uma cópia; quem pede confirma o hash com o da cadeia
        OffChainStore store = offChain;
        Credential c = store == null ? null : store.get(id);
        // só se entregam lotes, análises e certificados: os registos têm dados
        // pessoais e ids seguidos, e qualquer nó podia pedi-los um a um (RGPD)
        if (c == null || c.getType() == CredentialType.REGISTO_APICULTOR
                || c.getType() == CredentialType.REGISTO_APIARIO) {
            return null;
        }
        return c;
    }

    /**
     * Credenciais completas que este nó pode entregar a quem as pedir (#12).
     *
     * @param offChain armazém fora da cadeia deste nó
     */
    public void setOffChain(OffChainStore offChain) {
        this.offChain = offChain;
    }

    /**
     * Liga este nó a outro e fica com a cadeia e as pendentes dele.
     *
     * @param nodeAddress endereço do outro nó, //host:porta/apischain
     * @throws Exception se o outro nó não responder ou a cadeia dele for recusada
     */
    public void connect(String nodeAddress) throws Exception {
        RemoteNodeInterface node = (RemoteNodeInterface) RMI.getRemote(nodeAddress);
        // 1. primeiro a cadeia: sem ela não há chaves para verificar as transações pendentes
        sync(node);
        // 2. entrar na rede (recebe as pendentes e é dado a conhecer aos outros)
        addNode(node);
        // 3. outra vez, para o caso de ter entrado um bloco entre os passos 1 e 2
        sync(node);
        // 4. se é o outro que está atrasado, o último bloco faz com que ele peça os que lhe faltam
        //    (getChainSize: para comparar não é preciso trazer a cadeia toda)
        if (node.getChainSize() < chain.getSize()) {
            node.addBlock(chain.getLastBlock());
        }
    }

    /**
     * Pede a cadeia a um nó e acrescenta os blocos que faltam neste.
     */
    private void sync(RemoteNodeInterface node) throws Exception {
        // só se pede a cadeia (que pode ser grande) se a do outro nó tiver mais blocos
        if (node.getChainSize() <= chain.getSize()) {
            return;
        }
        for (Block block : poa.sync(node.getBlockChain())) {
            blockAdded(block);
        }
    }

    /**
     * Pede a cadeia a todos os nós que conhece. Uma cadeia recusada não impede
     * de usar a de outro nó.
     */
    private void syncWithNetwork() {
        for (Map.Entry<String, RemoteNodeInterface> e : network.entrySet()) {
            try {
                sync(e.getValue());
            } catch (RemoteException ex) {
                removeNode(e.getKey());
            } catch (Exception ex) {
                warn(ex, "Sincronizar com " + e.getKey());
            }
        }
    }

    /**
     * Entrou um bloco na cadeia: as suas transações saem das pendentes e ficam
     * marcadas como conhecidas, para não voltarem a entrar.
     */
    private void blockAdded(Block block) {
        for (String data : block.getTransactions()) {
            try {
                String signature = Transaction.fromBase64(data).getSignature();
                known.add(signature);
                transactions.removeIf(tx -> tx.getSignature().equals(signature));
            } catch (Exception ex) {
                warn(ex, "Ler as transações do bloco #" + block.getIndex());
            }
        }
        if (listener != null) {
            listener.onBlock(block);
        } else {
            System.out.println(address + " tem o bloco " + block);
        }
    }

    /**
     * Começa a propor blocos (só faz falta nas autoridades).
     *
     * @param timeout tempo a esperar pelo proponente antes de passar a vez (normalmente TIMEOUT)
     * @throws IOException se não for possível definir o tempo limite das ligações
     */
    public void startConsensus(long timeout) throws IOException {
        TimeoutSocketFactory.install();
        running = true;
        Thread thread = new Thread(() -> {
            while (running) {
                try {
                    // a pausa é antes, para um passo com erro também esperar
                    Thread.sleep(CHECK_INTERVAL);
                    consensusStep(timeout);
                } catch (Exception ex) {
                    warn(ex, "Consenso");
                }
            }
        }, "consenso " + address);
        // não impede o programa de terminar
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Deixa de propor blocos.
     */
    public void stopConsensus() {
        running = false;
    }

    /**
     * Um passo do consenso: vê se é este nó que tem de fazer avançar o próximo
     * bloco e, se for, propõe-no ou acaba o bloco em que votou.
     */
    private void consensusStep(long timeout) throws Exception {
        // 1. há alguma coisa para pôr num bloco?
        if (!poa.hasWork(transactions)) {
            workIndex = -1;
            return;
        }
        // 2. há quanto tempo se espera por este bloco? (recomeça a cada bloco novo)
        if (workIndex != chain.getSize()) {
            workIndex = chain.getSize();
            workStart = System.currentTimeMillis();
        }
        long elapsed = System.currentTimeMillis() - workStart;
        // 3. já assinou um bloco com este índice? só pode continuar com esse
        Block block = poa.getSignedBlock();
        if (block != null && poa.hasQuorum(block)) {
            // votou nele e o proponente não o enviou a tempo: acaba-o este nó
            if (elapsed >= timeout) {
                addBlock(block);
            }
            return;
        }
        // 4. senão, espera pela sua tentativa: 0, depois 1 tempo, depois mais 2 tempos
        int attempt = poa.getAttempt();
        if (attempt < 0 || elapsed < timeout * attempt * (attempt + 1) / 2) {
            return;
        }
        if (block == null) {
            block = poa.createBlock(transactions);
        }
        // 5. pedir os votos (quem não é autoridade devolve null)
        for (Map.Entry<String, RemoteNodeInterface> e : network.entrySet()) {
            try {
                Vote vote = e.getValue().vote(block);
                if (vote != null) {
                    block.addVote(vote);
                }
            } catch (RemoteException ex) {
                removeNode(e.getKey());
            }
        }
        // 6. com quórum, entra na cadeia deste nó e é enviado aos outros
        if (poa.hasQuorum(block)) {
            addBlock(block);
        }
    }

    /**
     * Avisa de um erro.
     */
    private void warn(Exception ex, String title) {
        if (listener != null) {
            listener.onException(ex, title);
        } else {
            System.out.println(address + ": " + title + ": " + ex.getMessage());
        }
    }
}
