package com.aryan.ecommerce_backend.order.controller;

import com.aryan.ecommerce_backend.common.Mapper;
import com.aryan.ecommerce_backend.order.dto.CheckoutRequest;
import com.aryan.ecommerce_backend.order.dto.OrderResponse;
import com.aryan.ecommerce_backend.order.dto.UpdateOrderStatusRequest;
import com.aryan.ecommerce_backend.order.entity.Order;
import com.aryan.ecommerce_backend.order.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @Operation(summary = "Create an order from the user's cart. Send an Idempotency-Key header "
            + "so a retry returns the same order instead of creating a second one.")
    @PostMapping("/checkout")
    public ResponseEntity<OrderResponse> checkout(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CheckoutRequest request) {

        String email = userDetails.getUsername();
        Order order;
        try {
            order = orderService.checkout(email, request.addressId(), idempotencyKey);
        } catch (DataIntegrityViolationException ex) {
            // Two requests with the same key raced. The database accepted one insert and
            // rolled this one back (including its stock decrement). Return the winner's order.
            order = orderService.findByIdempotencyKey(email, idempotencyKey)
                    .orElseThrow(() -> ex);
        }
        return ResponseEntity.ok(Mapper.toResponse(order));
    }

    @Operation(summary = "Get all orders for the authenticated user")
    @GetMapping
    public ResponseEntity<List<OrderResponse>> getMyOrders(@AuthenticationPrincipal UserDetails userDetails) {
        return ResponseEntity.ok(orderService.getOrdersForUser(userDetails.getUsername())
                .stream().map(Mapper::toResponse).toList());
    }

    @Operation(summary = "Get a specific order for the authenticated user")
    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> getById(
            @AuthenticationPrincipal UserDetails userDetails, @PathVariable Long id) {
        return ResponseEntity.ok(Mapper.toResponse(
                orderService.getById(userDetails.getUsername(), id)));
    }

    @Operation(summary = "Update an order's status (admin only)")
    @PutMapping("/{id}/status")
    public ResponseEntity<OrderResponse> updateStatus(@PathVariable Long id,
                                                      @Valid @RequestBody UpdateOrderStatusRequest request) {
        return ResponseEntity.ok(Mapper.toResponse(
                orderService.updateStatus(id, request.status())));
    }
}