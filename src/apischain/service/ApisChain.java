//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.service;

import apischain.consensus.ProofOfAuthority;
import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.identity.Credential;
import apischain.identity.CredentialType;
import apischain.identity.DigitalID;
import apischain.identity.OffChainStore;
import apischain.identity.Role;
import apischain.network.NodeListener;
import apischain.network.RemoteNodeInterface;
import apischain.network.RemoteNodeObject;
import apischain.network.TimeoutSocketFactory;
import apischain.transactions.Authority;
import apischain.transactions.GenesisTx;
import apischain.transactions.IssueCredentialTx;
import apischain.transactions.RevokeTx;
import apischain.transactions.Transaction;
import apischain.utils.RMI;
import apischain.utils.SecurityUtils;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * O serviço ApisChain: emitir, revogar e verificar credenciais.
 *
 * Emitir uma credencial faz sempre os mesmos passos:
 * 1. cria a credencial completa e o emissor assina-a;
 * 2. cria a transação com o HASH da credencial e o emissor assina-a;
 * 3. entrega a transação ao consenso (regras e votação das autoridades);
 * 4. só se for aceite, guarda a credencial completa fora da cadeia.
 *
 * Há dois modos:
 * - local (Fase 2 e testes): new ApisChain(pasta) cria na primeira vez as chaves
 *   das três autoridades (palavra-passe PASSWORD) e o bloco de génese, e o
 *   consenso corre todo neste programa;
 * - em rede (#12): cada interveniente corre o seu programa com o seu nó. A
 *   génese é criada uma vez (createGenesis), as transações são entregues à rede
 *   e só ficam confirmadas quando chega o bloco que as tem (onBlock).
 *
 * Em rede, este objeto é o NodeListener do nó e passa os avisos à janela
 * (setListener), porque o nó é criado antes da janela.
 *
 * Entidades e dados fictícios.
 */
public class ApisChain implements NodeListener {

    // palavra-passe das chaves das autoridades na demonstração
    public static final String PASSWORD = "abelha2026";
    // nomes das autoridades (nomes dos ficheiros das chaves)
    public static final String DGAV = "DGAV";
    public static final String LAB = "Laboratorio";
    public static final String DOP = "Certificador-DOP";

    private final String keysFolder;         // pasta das chaves (data/keys)
    private final String offChainFile;       // ficheiro das credenciais fora da cadeia
    private final ProofOfAuthority poa;      // consenso e cadeia
    private final OffChainStore offChain = new OffChainStore(); // credenciais completas
    private final RemoteNodeObject node;     // nó deste programa (null no modo local)
    private volatile NodeListener listener;  // janela que recebe os avisos do nó (pode ser null)

    // em rede: pasta partilhada com as chaves e o hash do bloco 0 (dentro da pasta dos dados)
    public static final String NETWORK_FOLDER = "rede";
    public static final String GENESIS_FILE = "genesis.hash";

    /**
     * Abre o serviço na pasta dada (cria tudo na primeira vez).
     *
     * @param folder pasta dos dados, por exemplo "data"
     * @throws Exception se os ficheiros existirem mas estiverem corrompidos
     */
    public ApisChain(String folder) throws Exception {
        // 1. pastas e ficheiros
        new File(folder).mkdirs();
        this.keysFolder = new File(folder, "keys").getPath();
        this.offChainFile = new File(folder, "offchain.dat").getPath();
        this.poa = new ProofOfAuthority(new File(folder, "blockchain.bc").getPath());
        this.node = null;
        if (new File(offChainFile).exists()) {
            offChain.load(offChainFile);
        }
        // 2. as três autoridades: criadas na primeira vez e carregadas nas seguintes
        DigitalID dgav = authority(DGAV, Role.DGAV);
        DigitalID lab = authority(LAB, Role.LAB);
        DigitalID dop = authority(DOP, Role.DOP);
        // 3. cadeia vazia: bloco de génese com as autoridades, assinado pela DGAV
        if (poa.getChain().getSize() == 0) {
            GenesisTx genesis = new GenesisTx(dgav.getDid(), List.of(
                    new Authority(dgav.getDid(), "DGAV", dgav.getPublicKeyBase64()),
                    new Authority(lab.getDid(), "LAB", lab.getPublicKeyBase64()),
                    new Authority(dop.getDid(), "DOP", dop.getPublicKeyBase64())));
            genesis.sign(DigitalID.loadPrivateKey(DGAV, PASSWORD, keysFolder));
            poa.addTransaction(genesis);
        }
    }

    /**
     * Modo em rede: arranca o nó deste interveniente, com a sua cópia da cadeia,
     * e liga-o a outro nó (como o NodeP2PGui do professor: Start e Ligar).
     *
     * @param dataFolder pasta dos dados de todos os nós deste computador, por exemplo "data"
     * @param me quem entra (null para o consumidor, que só verifica)
     * @param key chave privada de quem entra (null para o consumidor)
     * @param port porta do nó deste programa
     * @param connectTo endereço de um nó que já está na rede, //host:porta/apischain
     *                  (vazio só no primeiro nó, que tem de ser o que tem a génese)
     * @throws Exception se faltar a génese, a porta estiver ocupada ou o outro nó não responder
     */
    public ApisChain(String dataFolder, DigitalID me, PrivateKey key, int port, String connectTo)
            throws Exception {
        // 1. pastas: as chaves e o hash do bloco 0 são de todos; a cadeia e as credenciais são deste nó
        String network = new File(dataFolder, NETWORK_FOLDER).getPath();
        String folder = new File(dataFolder, me == null ? "consumidor-" + port : me.getName()).getPath();
        new File(folder).mkdirs();
        this.keysFolder = new File(network, "keys").getPath();
        this.offChainFile = new File(folder, "offchain.dat").getPath();
        if (new File(offChainFile).exists()) {
            offChain.load(offChainFile);
        }
        // 2. o hash do bloco 0, conhecido à partida (#38)
        Path genesis = Path.of(network, GENESIS_FILE);
        if (!Files.exists(genesis)) {
            throw new Exception("Falta criar a génese (separador Génese, com a DGAV)");
        }
        this.poa = new ProofOfAuthority(new File(folder, "blockchain.bc").getPath(), Files.readString(genesis).trim());
        // 3. só uma autoridade entrega a sua chave ao consenso (propõe e vota)
        boolean authority = me != null && (me.getRole() == Role.DGAV || me.getRole() == Role.LAB
                || me.getRole() == Role.DOP);
        if (authority) {
            poa.addAuthorityKey(me.getDid(), key);
        }
        // 4. desistir depressa de um computador desligado (também nos nós que não votam)
        TimeoutSocketFactory.install();
        // 5. publicar o nó e ligá-lo à rede (o connect traz a cadeia e verifica-a)
        this.node = new RemoteNodeObject(port, poa, this);
        try {
            node.setOffChain(offChain);
            RMI.startRemoteObject(node, node.getAdress());
            if (connectTo != null && !connectTo.isBlank()) {
                node.connect(connectTo.trim());
            } else if (poa.getChain().getSize() == 0) {
                throw new Exception("Este nó ainda não tem a cadeia: indique o endereço de um nó que a tenha");
            }
            // 6. as autoridades começam a propor blocos
            if (authority) {
                node.startConsensus(RemoteNodeObject.TIMEOUT);
            }
        } catch (Exception ex) {
            // o arranque falhou: retirar o nó E o registo RMI, para a porta poder
            // ser usada outra vez (senão a segunda tentativa dá "ObjID already in use")
            RMI.stopRemoteObject(node);
            RMI.stopRegistry(port);
            throw ex;
        }
    }

    /**
     * Cria as chaves das três autoridades e o bloco 0, que a DGAV assina, uma só
     * vez (#38). O hash do bloco 0 fica em rede/genesis.hash e a cadeia na pasta
     * da DGAV. Num sistema real cada autoridade criava a sua chave no seu
     * computador e só o .id e o .pub iam para a DGAV.
     *
     * @param dataFolder pasta dos dados, por exemplo "data"
     * @return hash do bloco 0
     * @throws Exception se a génese já existir
     */
    public static String createGenesis(String dataFolder) throws Exception {
        String network = new File(dataFolder, NETWORK_FOLDER).getPath();
        String keys = new File(network, "keys").getPath();
        Path genesis = Path.of(network, GENESIS_FILE);
        if (Files.exists(genesis)) {
            throw new Exception("A génese já existe: " + Files.readString(genesis).trim());
        }
        // 1. as chaves das três autoridades
        DigitalID dgav = DigitalID.create(DGAV, Role.DGAV, PASSWORD, keys);
        DigitalID lab = DigitalID.create(LAB, Role.LAB, PASSWORD, keys);
        DigitalID dop = DigitalID.create(DOP, Role.DOP, PASSWORD, keys);
        // 2. a génese com as autoridades, assinada pela DGAV
        PrivateKey key = DigitalID.loadPrivateKey(DGAV, PASSWORD, keys);
        GenesisTx tx = new GenesisTx(dgav.getDid(), List.of(
                new Authority(dgav.getDid(), "DGAV", dgav.getPublicKeyBase64()),
                new Authority(lab.getDid(), "LAB", lab.getPublicKeyBase64()),
                new Authority(dop.getDid(), "DOP", dop.getPublicKeyBase64())));
        tx.sign(key);
        // 3. o bloco 0, fora da votação (createGenesis da #11), na cadeia da DGAV
        File folder = new File(dataFolder, DGAV);
        folder.mkdirs();
        ProofOfAuthority poa = new ProofOfAuthority(new File(folder, "blockchain.bc").getPath());
        poa.addAuthorityKey(dgav.getDid(), key);
        Block block = poa.createGenesis(tx);
        // 4. o hash que todos os nós têm de conhecer
        Files.writeString(genesis, block.getCurrentHash());
        return block.getCurrentHash();
    }

    /**
     * Carrega (ou cria) uma autoridade e entrega a sua chave ao consenso.
     */
    private DigitalID authority(String name, Role role) throws Exception {
        if (!new File(keysFolder, name + ".id").exists()) {
            DigitalID.create(name, role, PASSWORD, keysFolder);
        }
        DigitalID id = DigitalID.load(name, keysFolder);
        poa.addAuthorityKey(id.getDid(), DigitalID.loadPrivateKey(name, PASSWORD, keysFolder));
        return id;
    }

    /**
     * Emite uma credencial (passos 1 a 4 descritos no início da classe).
     *
     * @param issuer identidade do emissor
     * @param key chave privada do emissor
     * @param type tipo da credencial
     * @param subject titular: DID do apicultor, id do apiário ou id do lote
     * @param subjectKey chave pública do titular (só no REGISTO_APICULTOR; senão "")
     * @param data dados da credencial (ficam fora da cadeia)
     * @return id da credencial
     * @throws Exception se o consenso recusar
     */
    public synchronized String issue(DigitalID issuer, PrivateKey key, CredentialType type, String subject,
            String subjectKey, Map<String, String> data) throws Exception {
        // 1. credencial completa, assinada pelo emissor
        String id = nextId(type, issuer.getDid());
        Credential c = new Credential(id, type, issuer.getDid(), subject, data);
        c.sign(key);
        // 2. transação com o hash da credencial, assinada pelo emissor
        IssueCredentialTx tx = new IssueCredentialTx(issuer.getDid(), id, type.name(), subject, c.getHash(), subjectKey);
        tx.sign(key);
        if (node == null) {
            // 3. consenso local (lança exceção se for recusada)
            poa.addTransaction(tx);
            // 4. aceite: guardar a credencial completa fora da cadeia
            offChain.put(c);
            offChain.save(offChainFile);
        } else {
            // 3. em rede: as regras são verificadas já, para avisar logo quem emite
            ApisChainServices.validate(tx, poa.getChain());
            // 4. a credencial completa fica guardada já, para este nó a poder
            //    entregar; só conta quando a transação estiver num bloco
            offChain.put(c);
            offChain.save(offChainFile);
            // 5. entregar à rede: as autoridades põem-na num bloco (chega pelo onBlock)
            node.addTransaction(tx);
        }
        return id;
    }

    /**
     * A DGAV revoga uma credencial.
     *
     * @param dgav identidade da DGAV
     * @param key chave privada da DGAV
     * @param credentialId credencial a revogar
     * @param reason motivo (sem dados pessoais: fica na cadeia)
     * @throws Exception se o consenso recusar
     */
    public synchronized void revoke(DigitalID dgav, PrivateKey key, String credentialId, String reason)
            throws Exception {
        RevokeTx tx = new RevokeTx(dgav.getDid(), credentialId, reason);
        tx.sign(key);
        if (node == null) {
            poa.addTransaction(tx);
        } else {
            ApisChainServices.validate(tx, poa.getChain());
            node.addTransaction(tx);
        }
    }

    /**
     * Verifica uma credencial e as credenciais emitidas sobre ela (por exemplo, um
     * lote com as suas análises e certificados). Não precisa de chave.
     *
     * @param id id da credencial ou do lote (o que está no QR do frasco)
     * @return linhas do resultado; a primeira diz se é de confiar
     */
    public synchronized List<String> verify(String id) {
        List<String> lines = new ArrayList<>();
        boolean ok = true;          // nenhuma falha
        boolean complete = true;    // todas as credenciais completas foram encontradas
        try {
            BlockChain chain = poa.getChain();
            // 1. a cadeia está íntegra?
            if (!chain.isValid()) {
                lines.add("NÃO CONFIAR: a cadeia está corrompida no bloco #" + chain.getInvalidIndex());
                return lines;
            }
            // 2. a credencial e as que foram emitidas sobre ela
            List<IssueCredentialTx> list = new ArrayList<>();
            IssueCredentialTx main = ApisChainServices.getCredential(id, chain);
            if (main != null) {
                list.add(main);
            }
            list.addAll(ApisChainServices.getCredentialsAbout(id, chain));
            if (list.isEmpty()) {
                lines.add("NÃO CONFIAR: " + id + " não existe na cadeia");
                return lines;
            }
            // 3. verificar cada uma
            for (IssueCredentialTx tx : list) {
                Credential c = findCredential(tx, chain);
                // sem a credencial completa (o nó do emissor pode estar desligado) não se
                // pode dizer que é falsa: fica por verificar (a não ser que esteja revogada)
                if (c == null && !ApisChainServices.isRevoked(tx.getCredentialId(), chain)) {
                    lines.add("SEM DADOS: " + tx.getCredentialType() + " " + tx.getCredentialId()
                            + ": a credencial completa não está em nenhum nó ligado (o emissor pode estar desligado)");
                    complete = false;
                    continue;
                }
                String problem = check(tx, c, chain);
                if (problem == null) {
                    lines.add("OK: " + tx.getCredentialType() + " " + tx.getCredentialId()
                            + " assinada por " + ApisChainServices.getRole(tx.getAuthor(), chain)
                            + " e igual à ancorada " + c.getData());
                } else {
                    lines.add("FALHA: " + tx.getCredentialType() + " " + tx.getCredentialId() + ": " + problem);
                    ok = false;
                }
            }
        } catch (Exception ex) {
            lines.add("FALHA: não foi possível verificar: " + ex.getMessage());
            ok = false;
        }
        // três resultados: uma falha pesa mais do que uma credencial que não se encontrou
        if (!ok) {
            lines.add(0, "NÃO CONFIAR: " + id);
        } else if (!complete) {
            lines.add(0, "NÃO FOI POSSÍVEL VERIFICAR: " + id);
        } else {
            lines.add(0, "AUTÊNTICO: " + id);
        }
        return lines;
    }

    /**
     * Verifica uma credencial ancorada contra a sua cópia fora da cadeia.
     *
     * @return null se estiver tudo certo, ou a descrição do problema
     */
    private String check(IssueCredentialTx tx, Credential c, BlockChain chain) throws Exception {
        // 1. não foi revogada
        if (ApisChainServices.isRevoked(tx.getCredentialId(), chain)) {
            return "revogada pela DGAV";
        }
        // 2. a credencial completa existe e é a mesma que foi ancorada
        if (c == null) {
            return "a credencial completa não existe fora da cadeia";
        }
        if (!c.getType().name().equals(tx.getCredentialType()) || !c.getSubject().equals(tx.getSubject())
                || !c.getIssuer().equals(tx.getAuthor())) {
            return "a credencial fora da cadeia não corresponde à ancorada";
        }
        // 3. ninguém a alterou: o hash tem de ser o que está na cadeia
        if (!c.getHash().equals(tx.getCredentialHash())) {
            return "ALTERADA fora da cadeia (o hash não coincide com o ancorado)";
        }
        // 4. foi assinada pelo emissor, com a chave que está na cadeia
        String key = ApisChainServices.getPublicKey(c.getIssuer(), chain);
        if (key == null || !c.isSignatureValid(SecurityUtils.publicKeyFromBase64(key))) {
            return "a assinatura não é do emissor";
        }
        return null;
    }

    /**
     * Credencial completa de uma transação. Primeiro neste nó; em rede, se não a
     * tiver (por exemplo, o consumidor), pede-a aos outros nós (#12). Não é
     * preciso confiar em quem responde: prefere-se a que tem o hash da cadeia e a
     * assinatura do emissor (o hash não cobre a assinatura), e o check recusa
     * qualquer outra.
     *
     * @return a credencial, ou null se nenhum nó a tiver
     */
    private Credential findCredential(IssueCredentialTx tx, BlockChain chain) {
        Credential found = offChain.get(tx.getCredentialId());
        if (found != null || node == null) {
            return found;
        }
        try {
            for (RemoteNodeInterface other : node.getNetwork()) {
                try {
                    Credential c = other.getCredential(tx.getCredentialId());
                    if (c != null && c.getHash().equals(tx.getCredentialHash()) && isSignedByIssuer(c, tx, chain)) {
                        return c;
                    }
                    if (c != null) {
                        found = c; // alterada: o check vai dizer que o hash não coincide
                    }
                } catch (Exception ex) {
                    // este nó não respondeu: tenta-se o seguinte
                }
            }
        } catch (Exception ex) {
            // sem rede: fica o que se encontrou
        }
        return found;
    }

    /**
     * A credencial foi assinada pelo emissor da transação, com a chave que está na cadeia?
     */
    private static boolean isSignedByIssuer(Credential c, IssueCredentialTx tx, BlockChain chain) {
        try {
            String key = ApisChainServices.getPublicKey(tx.getAuthor(), chain);
            return key != null && c.getIssuer().equals(tx.getAuthor())
                    && c.isSignatureValid(SecurityUtils.publicKeyFromBase64(key));
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Próximo id livre de um tipo: AP-0001, APIARIO-0001, LOTE-xxxxxx-0001, AN-0001, DOP-0001.
     * O lote leva os primeiros 6 carateres do DID do apicultor: há vários apicultores
     * e, em rede, dois podiam emitir ao mesmo tempo e ficar com o mesmo id (um seria
     * recusado e ficava pendente para sempre). Os outros tipos têm um só emissor.
     * Em rede, um id também está ocupado se ainda estiver pendente (emitido
     * aqui e à espera do bloco, ou pendente na rede).
     */
    private String nextId(CredentialType type, String issuerDid) throws Exception {
        String prefix;
        switch (type) {
            case REGISTO_APICULTOR:
                prefix = "AP-";
                break;
            case REGISTO_APIARIO:
                prefix = "APIARIO-";
                break;
            case LOTE:
                // did:apis:hGMds8jxbXW6vFgd -> LOTE-hGMds8-
                prefix = "LOTE-" + issuerDid.substring(issuerDid.lastIndexOf(':') + 1).substring(0, 6) + "-";
                break;
            case ANALISE_LOTE:
                prefix = "AN-";
                break;
            default:
                prefix = "DOP-";
                break;
        }
        int n = 1;
        while (isTaken(prefix + String.format("%04d", n))) {
            n++;
        }
        return prefix + String.format("%04d", n);
    }

    /**
     * O id já está na cadeia, neste nó ou pendente na rede?
     */
    private boolean isTaken(String id) throws Exception {
        if (ApisChainServices.getCredential(id, poa.getChain()) != null) {
            return true;
        }
        if (node == null) {
            return false;
        }
        if (offChain.contains(id)) {
            return true;
        }
        for (Transaction tx : node.getTransactions()) {
            if (tx instanceof IssueCredentialTx && ((IssueCredentialTx) tx).getCredentialId().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A credencial já está num bloco? (em rede, depois de emitir fica pendente)
     *
     * @param id id da credencial
     * @return true se estiver na cadeia
     */
    public boolean isConfirmed(String id) {
        try {
            return ApisChainServices.getCredential(id, poa.getChain()) != null;
        } catch (Exception ex) {
            return false;
        }
    }

    //:::::::::::::::::::: R E D E ::::::::::::::::::::::

    /**
     * Quem recebe os avisos do nó (a janela).
     *
     * @param listener janela, ou null
     */
    public void setListener(NodeListener listener) {
        this.listener = listener;
    }

    /**
     * @return nó deste programa (null no modo local)
     */
    public RemoteNodeObject getNode() {
        return node;
    }

    @Override
    public void onStart(String message) {
        NodeListener l = listener;
        if (l != null) {
            l.onStart(message);
        }
    }

    @Override
    public void onConnect(String address) {
        NodeListener l = listener;
        if (l != null) {
            l.onConnect(address);
        }
    }

    @Override
    public void onDisconnect(String address) {
        NodeListener l = listener;
        if (l != null) {
            l.onDisconnect(address);
        }
    }

    @Override
    public void onTransaction(Transaction transaction) {
        NodeListener l = listener;
        if (l != null) {
            l.onTransaction(transaction);
        }
    }

    @Override
    public void onBlock(Block block) {
        NodeListener l = listener;
        if (l != null) {
            l.onBlock(block);
        }
    }

    @Override
    public void onException(Exception e, String title) {
        NodeListener l = listener;
        if (l != null) {
            l.onException(e, title);
        } else {
            System.out.println(title + ": " + e.getMessage());
        }
    }

    public BlockChain getChain() {
        return poa.getChain();
    }

    public OffChainStore getOffChain() {
        return offChain;
    }

    public String getKeysFolder() {
        return keysFolder;
    }
}
