package com.musecafe.middleware.messaging;

/** Sends confirmations and alerts (UML D1). Callers send only after their own transaction commits. */
public interface MessageService {

    /** @return true if the message was delivered */
    boolean send(Message message);
}
