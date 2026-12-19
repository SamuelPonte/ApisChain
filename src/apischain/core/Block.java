//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em core.Block do Templar2026 (Prof. António Manso)            ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.core;

import apischain.utils.SecurityUtils;
import java.io.Serializable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Bloco da ApisChain: guarda várias transações (em Base64) e a raiz da árvore
 * de Merkle delas, como nos diapositivos das aulas ("agrupar as transações
 * numa MerkleTree e construir o bloco com o anterior e a raiz").
 *
 * Diferenças face ao bloco das aulas:
 * - não tem nonce nem dificuldade, porque o consenso é Proof of Authority
 *   e não Proof of Work (não há mineração);
 * - guarda o índice e a data;
 * - guarda a lista de transações e a raiz de Merkle; o hash do bloco usa a
 *   raiz e o número de transações (e não as transações), por isso uma
 *   transação alterada ou repetida faz o bloco deixar de ser válido;
 * - guarda quem o propôs (validator), a assinatura do proponente e os votos
 *   (assinaturas) das outras autoridades.
 */
public class Block implements Serializable {

    private final int index;                  // posição na cadeia (0 = génese)
    private final long timestamp;             // data de criação em milissegundos
    private final String previousHash;        // ligação ao bloco anterior
    private final List<String> transactions;  // transações serializadas em Base64
    private final String merkleRoot;          // raiz da árvore de Merkle das transações
    private final String validator;           // DID da autoridade que propôs o bloco
    private final String currentHash;         // hash do bloco
    private String signature;                 // assinatura do proponente sobre currentHash
    private final List<Vote> votes;           // votos das outras autoridades

    /**
     * Cria um bloco novo.
     *
     * @param index posição na cadeia
     * @param previousHash hash do bloco anterior
     * @param transactions transações em Base64
     * @param validator DID da autoridade que propõe o bloco
     */
    public Block(int index, String previousHash, List<String> transactions, String validator) {
        // 1. guardar os dados do bloco (uma cópia da lista, para não mudar por fora)
        this.index = index;
        this.timestamp = System.currentTimeMillis();
        this.previousHash = previousHash;
        this.transactions = new ArrayList<>(transactions);
        this.validator = validator;
        // 2. raiz de Merkle das transações
        this.merkleRoot = new MerkleTree(this.transactions).getRoot();
        // 3. calcular o hash
        this.currentHash = calculateHash();
        // 4. ainda sem assinatura nem votos: são acrescentados pelo consenso
        this.signature = "";
        this.votes = new ArrayList<>();
    }

    /**
     * Hash do bloco: índice, data, hash anterior, número de transações, raiz de
     * Merkle e validador.
     *
     * @return hash SHA3-256 em Base64
     */
    public String calculateHash() {
        // o "" no início obriga o Java a juntar como texto; sem ele, index + timestamp
        // seria uma SOMA de números e blocos diferentes podiam dar o mesmo resultado.
        // o número de transações entra porque [a, b, c] e [a, b, c, c] têm a mesma raiz:
        // sem ele, repetir a última transação não mudava o hash (como no Bitcoin, CVE-2012-2459)
        return SecurityUtils.getHash("" + index + "|" + timestamp + "|" + previousHash
                + "|" + transactions.size() + "|" + merkleRoot + "|" + validator);
    }

    /**
     * O bloco não foi alterado? O hash guardado tem de ser o hash do conteúdo
     * e a raiz guardada tem de ser a raiz das transações.
     *
     * @return true se o bloco estiver íntegro
     */
    public boolean isValid() {
        // 1. a raiz guardada é a das transações que lá estão? (apanha uma transação alterada)
        if (!merkleRoot.equals(new MerkleTree(transactions).getRoot())) {
            return false;
        }
        // 2. o hash guardado é o do conteúdo? (apanha um índice, data ou raiz alterados
        //    e a última transação repetida, porque o número de transações está no hash)
        return currentHash.equals(calculateHash());
    }

    /**
     * Prova de Merkle de uma transação deste bloco: mostra que ela está no
     * bloco só com os hashes do caminho até à raiz.
     *
     * @param transaction transação em Base64
     * @return prova (vazia se a transação não estiver no bloco)
     */
    public List<String> getMerkleProof(String transaction) {
        return new MerkleTree(transactions).getProof(transaction);
    }

    /**
     * APENAS PARA DEMONSTRAÇÃO E TESTES: troca uma transação do bloco, ou
     * acrescenta uma no fim, sem recalcular a raiz nem o hash (simula um bloco
     * adulterado no disco).
     *
     * @param position posição da transação no bloco (o tamanho da lista para
     *                 acrescentar no fim)
     * @param transaction nova transação em Base64
     */
    public void tamper(int position, String transaction) {
        if (position == transactions.size()) {
            transactions.add(transaction);
        } else {
            transactions.set(position, transaction);
        }
    }

    /**
     * Define a assinatura do proponente (chamado pelo consenso).
     *
     * @param signature assinatura em Base64
     */
    public void setSignature(String signature) {
        this.signature = signature;
    }

    /**
     * Acrescenta o voto de uma autoridade (chamado pelo consenso).
     *
     * @param vote voto assinado
     */
    public void addVote(Vote vote) {
        votes.add(vote);
    }

    public int getIndex() {
        return index;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getPreviousHash() {
        return previousHash;
    }

    public List<String> getTransactions() {
        return Collections.unmodifiableList(transactions);
    }

    public String getMerkleRoot() {
        return merkleRoot;
    }

    public String getValidator() {
        return validator;
    }

    public String getCurrentHash() {
        return currentHash;
    }

    public String getSignature() {
        return signature;
    }

    public List<Vote> getVotes() {
        return Collections.unmodifiableList(votes);
    }

    @Override
    public String toString() {
        String date = new SimpleDateFormat("dd/MM HH:mm:ss").format(new Date(timestamp));
        return "#" + index + " [" + date + "] " + currentHash.substring(0, 8) + " (" + transactions.size()
                + (transactions.size() == 1 ? " transação)" : " transações)") + (isValid() ? " OK" : " CORROMPIDO");
    }

    // mudou com a raiz de Merkle (#33) e com o número de transações no hash (#37)
    private static final long serialVersionUID = 202612190001L;
}
