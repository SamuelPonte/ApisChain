//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em RemoteNodeInterface do Distributed_2025                    ::://
//::  (blockchain02_transaction, Prof. António Manso)                       ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.network;

import apischain.core.Block;
import apischain.core.BlockChain;
import apischain.core.Vote;
import apischain.identity.Credential;
import apischain.transactions.Transaction;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * Métodos que um nó da ApisChain oferece aos outros nós pela rede (RMI).
 *
 * Tudo o que um método remoto recebe ou devolve viaja serializado, por isso
 * as transações têm de ser Serializable (já são, como nas aulas).
 *
 * Os métodos do consenso (vote, addBlock, getBlockChain) são da #11: ver
 * docs/rede_interface_remota.md.
 *
 * Diferenças face ao professor: as transações são objetos Transaction
 * assinados e não textos.
 */
public interface RemoteNodeInterface extends Remote {

    //::::::::::::::::::::::::: R E D E :::::::::::::::::::::::::

    /**
     * @return endereço deste nó, no formato //host:porta/nome
     * @throws RemoteException erro de comunicação
     */
    String getAdress() throws RemoteException;

    /**
     * Junta um nó à rede: este nó passa a conhecê-lo, ele passa a conhecer
     * este, e o nó novo é dado a conhecer a todos os outros.
     *
     * @param node nó novo
     * @throws RemoteException erro de comunicação
     */
    void addNode(RemoteNodeInterface node) throws RemoteException;

    /**
     * @return nós que este nó conhece
     * @throws RemoteException erro de comunicação
     */
    List<RemoteNodeInterface> getNetwork() throws RemoteException;

    //::::::::::::::::::: T R A N S A Ç Õ E S :::::::::::::::::::

    /**
     * Recebe uma transação assinada. Se já a conhece, não faz nada; senão
     * verifica a assinatura, guarda-a nas pendentes e envia-a aos outros nós.
     *
     * @param tx transação assinada
     * @throws RemoteException erro de comunicação
     */
    void addTransaction(Transaction tx) throws RemoteException;

    /**
     * @return transações pendentes (ainda não estão num bloco)
     * @throws RemoteException erro de comunicação
     */
    List<Transaction> getTransactions() throws RemoteException;

    //:::::::::::::::::::: C O N S E N S O ::::::::::::::::::::::

    /**
     * O proponente pede o voto deste nó num bloco.
     *
     * @param block bloco proposto, assinado pelo proponente
     * @return voto, ou null se recusar ou se este nó não for uma autoridade
     * @throws RemoteException erro de comunicação
     */
    Vote vote(Block block) throws RemoteException;

    /**
     * Recebe um bloco já votado. Se já o tem, não faz nada; senão verifica-o,
     * acrescenta-o à cadeia, tira as suas transações das pendentes e envia-o
     * aos outros nós.
     *
     * @param block bloco com as assinaturas
     * @throws RemoteException erro de comunicação
     */
    void addBlock(Block block) throws RemoteException;

    /**
     * @return cadeia deste nó, para outro nó se sincronizar (quem a recebe tem
     * de a verificar)
     * @throws RemoteException erro de comunicação
     */
    BlockChain getBlockChain() throws RemoteException;

    /**
     * Número de blocos da cadeia deste nó. Serve para saber se vale a pena
     * pedir a cadeia (getBlockChain envia-a toda pela rede) (#12).
     *
     * @return número de blocos
     * @throws RemoteException erro de comunicação
     */
    int getChainSize() throws RemoteException;

    //:::::::::::::::::::: F O R A   D A   C A D E I A ::::::::::::::::::::::

    /**
     * Credencial completa que este nó guarda fora da cadeia (a do emissor).
     * Só lotes, análises e certificados: os registos têm dados pessoais.
     * Quem a pede não precisa de confiar neste nó: só a aceita se o hash dela
     * for o que está na cadeia e a assinatura for do emissor (#12).
     *
     * @param id id da credencial
     * @return a credencial, ou null se este nó não a tiver
     * @throws RemoteException erro de comunicação
     */
    Credential getCredential(String id) throws RemoteException;
}
