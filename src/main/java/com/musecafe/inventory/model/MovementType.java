package com.musecafe.inventory.model;

/**
 * Stock movement kinds (UML D3, P2). CONSUMPTION and WASTE decrease stock, RECEIPT increases it, and
 * ADJUSTMENT records the signed difference between a counted quantity and the quantity on hand.
 */
public enum MovementType {
    RECEIPT,
    CONSUMPTION,
    WASTE,
    ADJUSTMENT
}
