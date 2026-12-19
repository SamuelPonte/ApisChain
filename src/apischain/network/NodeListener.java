//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em Nodelistener do Distributed_2025/blockchain02_transaction  ::://
//::  (Prof. António Manso)                                                 ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.network;

import apischain.core.Block;
import apischain.transactions.Transaction;

/**
 * Avisos do nó para a interface (ou para a consola, nos testes).
 *
 * Diferenças face ao Nodelistener do professor:
 * 1. onTransaction recebe a Transaction e não um texto;
 * 2. onDisconnect avisa quando um nó inativo sai da rede;
 * 3. onBlock avisa quando entra um bloco na cadeia deste nó (#11).
 */
public interface NodeListener {

    /**
     * O nó começou a receber chamadas.
     *
     * @param message mensagem com o endereço do nó
     */
    void onStart(String message);

    /**
     * Ligou-se um nó novo.
     *
     * @param address endereço do nó
     */
    void onConnect(String address);

    /**
     * Um nó deixou de responder e saiu da lista.
     *
     * @param address endereço do nó
     */
    void onDisconnect(String address);

    /**
     * Chegou uma transação nova (já verificada).
     *
     * @param transaction transação
     */
    void onTransaction(Transaction transaction);

    /**
     * Entrou um bloco na cadeia deste nó (já verificado e com quórum).
     *
     * @param block bloco
     */
    void onBlock(Block block);

    /**
     * Aconteceu um erro (por exemplo, uma transação recusada).
     *
     * @param e exceção
     * @param title o que se estava a fazer
     */
    void onException(Exception e, String title);
}
