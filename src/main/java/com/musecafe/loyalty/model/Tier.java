package com.musecafe.loyalty.model;

/**
 * Loyalty tier from lifetime points earned (UML D6): BRONZE 0, SILVER 1000, GOLD 5000.
 * {@link #forPoints} returns the highest tier whose threshold is ≤ the points (BRONZE for zero or negative values).
 */
public enum Tier {
    BRONZE(0),
    SILVER(1000),
    GOLD(5000);

    private final int minimumLifetimePoints;

    Tier(int minimumLifetimePoints) {
        this.minimumLifetimePoints = minimumLifetimePoints;
    }

    public int getMinimumLifetimePoints() {
        return minimumLifetimePoints;
    }

    public static Tier forPoints(int lifetimePoints) {
        Tier result = BRONZE;
        for (Tier tier : values()) {
            if (lifetimePoints >= tier.minimumLifetimePoints) {
                result = tier;
            }
        }
        return result;
    }
}
