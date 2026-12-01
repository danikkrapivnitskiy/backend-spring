package com.example.tasks.category;

/** Category as seen by the service layer; the API maps it to its own response record. */
public record Category(long id, String name) {}
