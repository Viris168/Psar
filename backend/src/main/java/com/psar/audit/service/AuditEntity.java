package com.psar.audit.service;

/** Names stored in audit_logs.entity. Login rows use {@link AuditService#AUTH}. */
public final class AuditEntity {

    public static final String USER = "USER";
    public static final String DELIVERY_COMPANY = "DELIVERY_COMPANY";
    public static final String CATEGORY = "CATEGORY";
    public static final String PRODUCT = "PRODUCT";
    public static final String PRODUCT_IMAGE = "PRODUCT_IMAGE";
    public static final String SUPPLIER = "SUPPLIER";
    public static final String PURCHASE_ORDER = "PURCHASE_ORDER";
    public static final String STOCK_ADJUSTMENT = "STOCK_ADJUSTMENT";
    public static final String ORDER = "ORDER";
    public static final String PAYMENT = "PAYMENT";
    public static final String PROMOTION = "PROMOTION";
    public static final String POINT_RULE = "POINT_RULE";
    public static final String REWARD = "REWARD";
    public static final String POINTS_ADJUSTMENT = "POINTS_ADJUSTMENT";
    public static final String SUBSCRIPTION_PLAN = "SUBSCRIPTION_PLAN";
    public static final String SUBSCRIPTION = "SUBSCRIPTION";

    private AuditEntity() {
    }
}
