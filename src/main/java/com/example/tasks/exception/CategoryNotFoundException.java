package com.example.tasks.exception;

public class CategoryNotFoundException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    public static final String CODE = "CATEGORY_NOT_FOUND";

    public CategoryNotFoundException(long id) {
        super(CODE, "Category " + id + " was not found");
    }
}
