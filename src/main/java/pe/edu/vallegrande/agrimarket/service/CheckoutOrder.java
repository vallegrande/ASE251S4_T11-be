package pe.edu.vallegrande.agrimarket.service;

import pe.edu.vallegrande.agrimarket.dto.OrderWithDetailsDTO;
import pe.edu.vallegrande.agrimarket.model.sql.Order;

public record CheckoutOrder(Order order, OrderWithDetailsDTO response) {
}
