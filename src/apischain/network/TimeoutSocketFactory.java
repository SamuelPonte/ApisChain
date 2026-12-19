//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
//::  ApisChain · Certificação descentralizada da origem do mel             ::://
//::  Computação Distribuída 2026/2027 · ESTT · Instituto Politécnico Tomar ::://
//::  Samuel Ponte (27227) e André Vassalo (27454)                          ::://
//::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::::://
package apischain.network;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.rmi.server.RMISocketFactory;

/**
 * Sockets do RMI que desistem depressa de um computador desligado.
 *
 * Por omissão o RMI esperou 21 segundos por um computador que não existe, mais
 * do que o tempo limite do proponente: enquanto ele esperava, passava a vez à
 * seguinte e as duas autoridades assinavam blocos diferentes.
 */
public class TimeoutSocketFactory extends RMISocketFactory {

    // tempo máximo para ligar a outro nó, em milissegundos (menor do que RemoteNodeObject.TIMEOUT)
    private static final int CONNECT_TIMEOUT = 2000;

    /**
     * Passa a usar estes sockets em todas as chamadas RMI deste programa.
     *
     * @throws IOException se não for possível mudar os sockets
     */
    public static void install() throws IOException {
        // o Java só deixa definir uma vez por programa
        if (RMISocketFactory.getSocketFactory() == null) {
            RMISocketFactory.setSocketFactory(new TimeoutSocketFactory());
        }
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT);
        return socket;
    }

    @Override
    public ServerSocket createServerSocket(int port) throws IOException {
        return new ServerSocket(port);
    }
}
