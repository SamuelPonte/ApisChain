//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::  Baseado em utils.MerkleTree do Distributed_2025 (Prof. António Manso) ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.core;

import apischain.utils.SecurityUtils;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Árvore de Merkle das transações de um bloco.
 *
 * As folhas são os hashes das transações; cada nível acima junta os hashes
 * dois a dois e calcula o hash do par; o topo é a raiz. O bloco guarda só a
 * raiz no seu hash: se uma transação mudar, a raiz muda e o bloco deixa de
 * ser válido. A prova de Merkle mostra que uma transação está na árvore só
 * com os hashes do caminho até à raiz, sem as outras transações.
 *
 * Alterações face à MerkleTree do professor:
 * 1. o hash é SHA3-256 em Base64 (SecurityUtils.getHash), como no resto do
 *    projeto; o do professor usava String.hashCode(), que não é criptográfico;
 * 2. num nível com número ímpar de hashes, o último junta-se consigo próprio
 *    (como na Bitcoin); no professor ficava sozinho e a prova do último
 *    elemento não verificava, porque a getProof já o repete;
 * 3. no isValid() a comparação dos níveis estava trocada (faltava o "!"):
 *    uma árvore certa dava falsa;
 * 4. os elementos são as transações em Base64 (List<String>) e os campos são
 *    privados; ficaram só os métodos que a ApisChain usa;
 * 5. uma árvore sem elementos tem raiz "" (no professor dava erro).
 */
public final class MerkleTree implements Serializable {

    // níveis da árvore: o nível 0 é o topo (a raiz) e o último são as folhas
    private final List<List<String>> hashTree = new ArrayList<>();
    // elementos da árvore (transações em Base64)
    private final List<String> elements = new ArrayList<>();

    /**
     * Constrói a árvore de Merkle de uma lista de elementos.
     *
     * @param listOfData elementos (transações em Base64)
     */
    public MerkleTree(List<String> listOfData) {
        // 1. guardar os elementos
        elements.addAll(listOfData);
        // 2. as folhas são os hashes dos elementos
        List<String> leafs = new ArrayList<>();
        for (String elem : listOfData) {
            leafs.add(getHashValue(elem));
        }
        // 3. construir os níveis de baixo para cima
        makeTree(leafs);
    }

    /**
     * Raiz da árvore (o topo).
     *
     * @return hash da raiz, ou "" se a árvore não tiver elementos
     */
    public String getRoot() {
        if (hashTree.isEmpty() || hashTree.get(0).isEmpty()) {
            return "";
        }
        return hashTree.get(0).get(0);
    }

    /**
     * Constrói a árvore a partir de um nível e chama-se a si própria para o
     * nível de cima, até chegar a um só hash (a raiz).
     *
     * @param hashList hashes do nível atual
     */
    private void makeTree(List<String> hashList) {
        // 1. o nível atual entra no início da árvore (o topo fica sempre no índice 0)
        hashTree.add(0, hashList);
        // 2. um só hash (ou nenhum): chegou ao topo
        if (hashList.size() <= 1) {
            return;
        }
        // 3. o nível de cima: juntar os hashes dois a dois
        List<String> newLevel = new ArrayList<>();
        for (int i = 0; i < hashList.size(); i += 2) {
            String left = hashList.get(i);
            // se não houver elemento à direita, o último junta-se consigo próprio
            String right = (i + 1 < hashList.size()) ? hashList.get(i + 1) : left;
            newLevel.add(getHashValue(left + right));
        }
        // 4. construir o nível seguinte
        makeTree(newLevel);
    }

    /**
     * Prova de Merkle de um elemento: os hashes "irmãos" do caminho da folha
     * até ao topo, e por fim a raiz.
     *
     * @param data elemento (transação em Base64)
     * @return lista de hashes da prova (vazia se o elemento não estiver na árvore)
     */
    public List<String> getProof(String data) {
        List<String> proof = new ArrayList<>();
        // 1. posição do elemento
        int index = elements.indexOf(data);
        if (index < 0) {
            return proof; // não está na árvore: prova vazia
        }
        // 2. subir das folhas (último nível) até ao topo
        return getProof(index, hashTree.size() - 1, proof);
    }

    /**
     * Acrescenta à prova o irmão do hash na posição index do nível dado e
     * sobe um nível.
     */
    private List<String> getProof(int index, int level, List<String> proof) {
        if (level > 0) { // ainda não chegou ao topo
            List<String> hashs = hashTree.get(level);
            if (index % 2 == 0) {
                // posição par: o irmão está à direita (ou é ele próprio, se for o último)
                proof.add(index + 1 < hashs.size() ? hashs.get(index + 1) : hashs.get(index));
            } else {
                // posição ímpar: o irmão está à esquerda
                proof.add(hashs.get(index - 1));
            }
            // no nível de cima a posição é metade
            return getProof(index / 2, level - 1, proof);
        }
        // topo: a prova acaba com a raiz
        proof.add(getRoot());
        return proof;
    }

    /**
     * Verifica a prova de Merkle de um elemento: recalcula os hashes até ao
     * topo e compara com a raiz que está no fim da prova.
     *
     * @param data elemento (transação em Base64)
     * @param proof prova devolvida por getProof
     * @return true se a prova for válida
     */
    public static boolean isProofValid(String data, List<String> proof) {
        if (proof.isEmpty()) {
            return false;
        }
        return isProofValid(getHashValue(data), proof, 0);
    }

    /**
     * Verifica a prova a partir da posição indexOfList. A prova não diz se o
     * irmão está à direita ou à esquerda, por isso experimenta os dois lados.
     */
    private static boolean isProofValid(String currentHash, List<String> proof, int indexOfList) {
        // 1. chegou ao fim da prova: o hash calculado tem de ser a raiz
        if (indexOfList == proof.size() - 1) {
            return currentHash.equals(proof.get(proof.size() - 1));
        }
        // 2. irmão à direita
        if (isProofValid(getHashValue(currentHash + proof.get(indexOfList)), proof, indexOfList + 1)) {
            return true;
        }
        // 3. irmão à esquerda
        return isProofValid(getHashValue(proof.get(indexOfList) + currentHash), proof, indexOfList + 1);
    }

    /**
     * A árvore está íntegra? As folhas têm de ser os hashes dos elementos e
     * cada hash tem de ser o hash do par de baixo.
     *
     * @return true se a árvore estiver íntegra
     */
    public boolean isValid() {
        // 1. as folhas (último nível) são os hashes dos elementos
        List<String> leafs = hashTree.get(hashTree.size() - 1);
        for (int i = 0; i < elements.size(); i++) {
            if (!getHashValue(elements.get(i)).equals(leafs.get(i))) {
                return false;
            }
        }
        // 2. cada nível é calculado a partir do nível de baixo
        for (int level = 0; level < hashTree.size() - 1; level++) {
            List<String> below = hashTree.get(level + 1);
            for (int index = 0; index < hashTree.get(level).size(); index++) {
                String left = below.get(index * 2);
                String right = (index * 2 + 1 < below.size()) ? below.get(index * 2 + 1) : left;
                if (!hashTree.get(level).get(index).equals(getHashValue(left + right))) {
                    return false;
                }
            }
        }
        return true;
    }

    public List<List<String>> getHashTree() {
        return hashTree;
    }

    public List<String> getElements() {
        return elements;
    }

    /**
     * Hash usado na árvore: SHA3-256 em Base64.
     *
     * @param data texto
     * @return hash
     */
    public static String getHashValue(String data) {
        return SecurityUtils.getHash(data);
    }

    @Override
    public String toString() {
        return "MerkleTree (" + elements.size() + " elementos, raiz " + getRoot() + ")";
    }

    private static final long serialVersionUID = 202612150001L;
}
