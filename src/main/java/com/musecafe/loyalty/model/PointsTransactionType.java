package com.musecafe.loyalty.model;

/** Ledger entry type (UML D6). Points are always stored as a positive magnitude; the type gives the direction. */
public enum PointsTransactionType {
    EARN,
    REDEEM,
    REVERSAL
}
