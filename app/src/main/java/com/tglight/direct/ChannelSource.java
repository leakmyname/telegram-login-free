package com.tglight.direct;

import java.util.List;

/**
 * Where "own channels" come from. Two implementations exist: the built-in
 * {@link LocalStore} and the optional self-hosted server ({@link RemoteSource}).
 */
public interface ChannelSource {
    String label();

    boolean ping();

    List<Channel> channels(String query);

    /** Returns null when the channel is unknown to this source. */
    Page page(String user, int limit, long before);

    boolean remove(String user, String token);

    /** Optional relay for t.me pages; null when the source cannot proxy. */
    String fetchTg(String path);
}
