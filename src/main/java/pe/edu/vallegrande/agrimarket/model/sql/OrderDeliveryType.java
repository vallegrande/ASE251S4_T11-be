package pe.edu.vallegrande.agrimarket.model.sql;

public enum OrderDeliveryType {
    PICKUP("recogida");

    private final String value;

    OrderDeliveryType(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }
}
