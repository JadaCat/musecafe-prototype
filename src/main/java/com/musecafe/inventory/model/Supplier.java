package com.musecafe.inventory.model;

import com.musecafe.common.BaseEntity;
import com.musecafe.common.ValidationException;

/** Stock supplier (UML D3). Items reference their preferred supplier by ID. */
public class Supplier extends BaseEntity {

    private String name;
    private String contactEmail;
    private String phoneNumber;

    public Supplier(String name, String contactEmail, String phoneNumber) {
        if (name == null || name.isBlank()) {
            throw new ValidationException("Supplier name is required");
        }
        this.name = name.trim();
        this.contactEmail = contactEmail;
        this.phoneNumber = phoneNumber;
    }

    public void updateContactDetails(String contactEmail, String phoneNumber) {
        this.contactEmail = contactEmail;
        this.phoneNumber = phoneNumber;
        markUpdated();
    }

    public String getName() {
        return name;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }
}
