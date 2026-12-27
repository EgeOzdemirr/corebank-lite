package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.util.List;

/** Where the events go. May block, so it is never called on a request's thread. */
@FunctionalInterface
interface RefusalSender {

    /** Sends the messages and returns those that may not have arrived, to be sent again. */
    List<RefusalMessage> send(List<RefusalMessage> messages);
}
