package com.musecafe.account.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Customer details composed inside a {@link UserAccount} (UML D2). Its identifier is the customerId used by
 * other modules. Created and changed only through the owning account (package-private members).
 */
public class CustomerProfile extends BaseEntity {

    private String firstName;
    private String lastName;
    private String phoneNumber;

    CustomerProfile(String firstName, String lastName, String phoneNumber) {
        apply(firstName, lastName, phoneNumber);
    }

    /**
     * Persistence reconstruction only (IC1): rebuilds a stored profile with its stored identifier (the customerId)
     * and timestamps. The same name validation as creation applies. Attach the result to its account with
     * {@link UserAccount#restoreCustomerProfile(CustomerProfile)}; business code creates profiles through
     * {@link UserAccount#attachCustomerProfile}.
     */
    public CustomerProfile(UUID id, String firstName, String lastName, String phoneNumber,
                           LocalDateTime createdAt, LocalDateTime updatedAt) {
        super(id, createdAt, updatedAt);
        apply(firstName, lastName, phoneNumber);
    }

    void updateDetails(String firstName, String lastName, String phoneNumber) {
        apply(firstName, lastName, phoneNumber);
        markUpdated();
    }

    public String getFullName() {
        return firstName + " " + lastName;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    private void apply(String firstName, String lastName, String phoneNumber) {
        if (firstName == null || firstName.isBlank() || lastName == null || lastName.isBlank()) {
            throw new ValidationException("First and last name are required");
        }
        this.firstName = firstName.trim();
        this.lastName = lastName.trim();
        this.phoneNumber = phoneNumber;
    }
}
