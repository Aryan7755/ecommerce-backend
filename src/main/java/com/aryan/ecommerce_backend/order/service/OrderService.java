package com.aryan.ecommerce_backend.order.service;

import com.aryan.ecommerce_backend.cart.entity.Cart;
import com.aryan.ecommerce_backend.cart.entity.CartItem;
import com.aryan.ecommerce_backend.cart.service.CartService;
import com.aryan.ecommerce_backend.exception.BadRequestException;
import com.aryan.ecommerce_backend.exception.ResourceNotFoundException;
import com.aryan.ecommerce_backend.order.entity.Order;
import com.aryan.ecommerce_backend.order.entity.OrderItem;
import com.aryan.ecommerce_backend.order.entity.OrderStatus;
import com.aryan.ecommerce_backend.order.repository.OrderRepository;
import com.aryan.ecommerce_backend.product.entity.Product;
import com.aryan.ecommerce_backend.product.repository.ProductRepository;
import com.aryan.ecommerce_backend.user.entity.Address;
import com.aryan.ecommerce_backend.user.entity.User;
import com.aryan.ecommerce_backend.user.repository.AddressRepository;
import com.aryan.ecommerce_backend.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
public class OrderService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 64;

    private final OrderRepository orderRepository;
    private final CartService cartService;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final AddressRepository addressRepository;
    private static final Map<OrderStatus, Set<OrderStatus>> VALID_TRANSITIONS = Map.of(
            OrderStatus.PENDING, Set.of(OrderStatus.PAID, OrderStatus.CANCELLED),
            OrderStatus.PAID, Set.of(OrderStatus.SHIPPED, OrderStatus.CANCELLED),
            OrderStatus.SHIPPED, Set.of(OrderStatus.DELIVERED),
            OrderStatus.DELIVERED, Set.of(),
            OrderStatus.CANCELLED, Set.of()
    );

    /** Checkout without an idempotency key (kept for internal callers and unit tests). */
    @Transactional
    public Order checkout(String userEmail, Long addressId) {
        return checkout(userEmail, addressId, null);
    }

    /**
     * Places an order from the user's cart.
     * If idempotencyKey was already used by this user, the original order is returned
     * and nothing else happens (no second order, no second stock decrement).
     */
    @Transactional
    public Order checkout(String userEmail, Long addressId, String rawIdempotencyKey) {
        String idempotencyKey = normalizeKey(rawIdempotencyKey);

        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        // A retry must get the original order back even though the cart is empty by now.
        if (idempotencyKey != null) {
            Optional<Order> alreadyPlaced =
                    orderRepository.findByUserIdAndIdempotencyKey(user.getId(), idempotencyKey);
            if (alreadyPlaced.isPresent()) {
                return alreadyPlaced.get();
            }
        }

        Address address = addressRepository.findById(addressId)
                .orElseThrow(() -> new ResourceNotFoundException("Address not found"));

        if (!address.getUser().getEmail().equals(userEmail)) {
            throw new SecurityException("Cannot use another user's address");
        }

        Cart cart = cartService.getCart(userEmail);
        if (cart.getItems().isEmpty()) {
            throw new BadRequestException("Cart is empty");
        }

        // Early check for a quick, friendly failure. This is NOT the real protection:
        // another buyer can still take the stock after this loop. The atomic
        // decrementStock() call below is what actually prevents overselling.
        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();
            if (product.getStockQuantity() < cartItem.getQuantity()) {
                throw new IllegalStateException(
                        "Insufficient stock for product: " + product.getName());
            }
        }

        Order order = Order.builder()
                .user(user)
                .address(address)
                .status(OrderStatus.PENDING)
                .idempotencyKey(idempotencyKey)
                .build();

        BigDecimal total = BigDecimal.ZERO;

        for (CartItem cartItem : cart.getItems()) {
            Product product = cartItem.getProduct();

            OrderItem orderItem = OrderItem.builder()
                    .order(order)
                    .product(product)
                    .quantity(cartItem.getQuantity())
                    .priceAtPurchase(product.getPrice())  // SNAPSHOT taken here
                    .build();

            order.getItems().add(orderItem);

            total = total.add(product.getPrice()
                    .multiply(BigDecimal.valueOf(cartItem.getQuantity())));

            // Atomic decrement: the database checks and subtracts in one step.
            // 0 rows updated means someone else took the stock first.
            int updated = productRepository.decrementStock(product.getId(), cartItem.getQuantity());
            if (updated == 0) {
                throw new IllegalStateException(
                        "Insufficient stock for product: " + product.getName());
            }
        }

        order.setTotalAmount(total);
        orderRepository.save(order);

        cartService.clearCart(userEmail);

        return order;
    }

    /**
     * Used by the controller after a race: two requests with the same key arrived together,
     * the database accepted only one insert, and the loser needs to return the winner's order.
     */
    @Transactional(readOnly = true)
    public Optional<Order> findByIdempotencyKey(String userEmail, String rawIdempotencyKey) {
        String key = normalizeKey(rawIdempotencyKey);
        if (key == null) {
            return Optional.empty();
        }
        return userRepository.findByEmail(userEmail)
                .flatMap(user -> orderRepository.findByUserIdAndIdempotencyKey(user.getId(), key));
    }

    private static String normalizeKey(String key) {
        if (key == null) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw new BadRequestException(
                    "Idempotency-Key must be at most " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return trimmed;
    }


    @Transactional
    public Order updateStatus(Long orderId, OrderStatus newStatus) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        Set<OrderStatus> allowedNext = VALID_TRANSITIONS.get(order.getStatus());
        if (!allowedNext.contains(newStatus)) {
            throw new IllegalStateException(
                    "Cannot transition order from " + order.getStatus() + " to " + newStatus);
        }

        order.setStatus(newStatus);
        return orderRepository.save(order);
    }

    public List<Order> getOrdersForUser(String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return orderRepository.findByUserId(user.getId());
    }

    public Order getById(String userEmail, Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        if (!order.getUser().getEmail().equals(userEmail)) {
            throw new SecurityException("Cannot view another user's order");
        }
        return order;
    }
}