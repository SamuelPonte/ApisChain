//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em RemoteNodeObject do Distributed_2025                       ::://
//::  (blockchain02_transaction, Prof. António Manso)                       ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.network;

import apischain.core.BlockChain;
import apischain.service.ApisChainServices;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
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
 */
public class RemoteNodeObject extends UnicastRemoteObject implements RemoteNodeInterface {

    // nome com que o objeto é publicado no registo RMI
    public static final String REMOTE_OBJECT_NAME = "apischain";

    private final String address;                                              // //host:porta/apischain
    private final BlockChain chain;                                            // cadeia deste nó (para verificar assinaturas)
    private final NodeListener listener;                                       // avisos para a interface (pode ser null)
    private final Map<String, RemoteNodeInterface> network = new ConcurrentHashMap<>(); // endereço → nó
    private final List<Transaction> transactions = new CopyOnWriteArrayList<>();          // pendentes, pela ordem de chegada
    private final Set<String> known = ConcurrentHashMap.newKeySet();                       // assinaturas das que já se viram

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
        // 1. exportar o objeto nessa porta (é o UnicastRemoteObject que recebe as chamadas)
        super(port);
        // 2. endereço RMI deste nó
        String host = InetAddress.getLocalHost().getHostAddress();
        this.address = RMI.getRemoteName(host, port, REMOTE_OBJECT_NAME);
        this.chain = chain;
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
}
