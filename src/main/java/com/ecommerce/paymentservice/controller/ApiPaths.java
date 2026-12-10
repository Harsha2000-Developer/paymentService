package com.ecommerce.paymentservice.controller;

/** URL paths of the API. The major version is part of the path. */
public final class ApiPaths {

    /** Version 1 prefix. */
    public static final String V1 = "/api/v1";
    /** Payments by order. */
    public static final String PAYMENTS = V1 + "/payments";

    private ApiPaths() {}
}
