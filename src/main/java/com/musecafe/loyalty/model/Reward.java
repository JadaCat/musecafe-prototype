package com.musecafe.loyalty.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.Money;
import com.musecafe.common.ValidationException;
import java.util.Objects;

/**
 * A reward redeemable for points (UML D6). pointsCost &gt; 0 and discountAmount &gt; 0. Must be active to be quoted as
 * eligible or newly redeemed; deactivation is permanent and does not affect redemptions already made.
 */
public class Reward extends BaseEntity {

    private String name;
    private String description;
    private int pointsCost;
    private Money discountAmount;
    private boolean active;

    public Reward(String name, String description, int pointsCost, Money discountAmount) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Reward name is required");
        }
        if (pointsCost <= 0) {
            throw new ValidationException("Points cost must be greater than zero");
        }
        Objects.requireNonNull(discountAmount, "discountAmount");
        if (discountAmount.isZero()) {
            throw new ValidationException("Discount amount must be greater than zero");
        }
        this.name = name.trim();
        this.description = description;
        this.pointsCost = pointsCost;
        this.discountAmount = discountAmount;
        this.active = true;
    }

    /** discountAmount capped at the order subtotal. */
    public Money calculateDiscount(Money orderSubtotal) {
        return discountAmount.min(Objects.requireNonNull(orderSubtotal, "orderSubtotal"));
    }

    /** Idempotent. */
    public void deactivate() {
        if (active) {
            active = false;
            markUpdated();
        }
    }

    public boolean isActive() {
        return active;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public int getPointsCost() {
        return pointsCost;
    }

    public Money getDiscountAmount() {
        return discountAmount;
    }
}
