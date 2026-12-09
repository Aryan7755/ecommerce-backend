package com.aryan.ecommerce_backend.order.service;

import com.aryan.ecommerce_backend.cart.entity.Cart;
import com.aryan.ecommerce_backend.cart.entity.CartItem;
import com.aryan.ecommerce_backend.cart.service.CartService;
import com.aryan.ecommerce_backend.exception.BadRequestException;
import com.aryan.ecommerce_backend.exception.ResourceNotFoundException;
import com.aryan.ecommerce_backend.order.entity.Order;
import com.aryan.ecommerce_backend.order.entity.OrderStatus;
import com.aryan.ecommerce_backend.order.repository.OrderRepository;
import com.aryan.ecommerce_backend.product.entity.Product;
import com.aryan.ecommerce_backend.product.repository.ProductRepository;
import com.aryan.ecommerce_backend.user.entity.Address;
import com.aryan.ecommerce_backend.user.entity.User;
import com.aryan.ecommerce_backend.user.repository.AddressRepository;
import com.aryan.ecommerce_backend.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceFailureTest {

    private static final String EMAIL = "buyer@test.com";

    @Mock private OrderRepository orderRepository;
    @Mock private CartService cartService;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;
    @Mock private AddressRepository addressRepository;
    @Mock private Address buyersAddress;

    @InjectMocks private OrderService orderService;

    private User buyer;
    private Product phone;   // price 500,  stock 10
    private Product laptop;  // price 4000, stock 5

    @BeforeEach
    void setUp() {
        buyer = User.builder().id(1L).name("Buyer").email(EMAIL).build();
        phone = Product.builder().name("Phone")
                .price(new BigDecimal("500")).stockQuantity(10).build();
        laptop = Product.builder().name("Laptop")
                .price(new BigDecimal("4000")).stockQuantity(5).build();

        // lenient: checkout() does not ask who owns the address today.
        // After the ownership fix it does, and these tests keep working.
        lenient().when(buyersAddress.getUser()).thenReturn(buyer);
    }

    // ---------- helpers ----------

    private Cart emptyCart() {
        return Cart.builder().id(1L).user(buyer).build();
    }

    private void addToCart(Cart cart, Product product, int quantity) {
        cart.getItems().add(CartItem.builder().cart(cart).product(product).quantity(quantity).build());
    }

    private void givenCheckoutPrerequisites(Cart cart) {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(buyer));
        when(addressRepository.findById(5L)).thenReturn(Optional.of(buyersAddress));
        when(cartService.getCart(EMAIL)).thenReturn(cart);
    }

    // =====================================================
    // checkout: lookups
    // =====================================================

    @Test
    void checkout_userNotFound_throws() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 5L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");

        verifyNoInteractions(addressRepository, cartService, orderRepository);
    }

    @Test
    void checkout_addressNotFound_throws() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(buyer));
        when(addressRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 5L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Address not found");

        verifyNoInteractions(cartService, orderRepository);
    }

    // =====================================================
    // checkout: ownership. This test FAILS on today's code (real bug).
    // =====================================================

    @Test
    void checkout_addressBelongsToAnotherUser_throwsSecurityException() {
        User stranger = User.builder().id(2L).name("Stranger").email("stranger@test.com").build();
        Address strangersAddress = mock(Address.class);
        when(strangersAddress.getUser()).thenReturn(stranger);

        Cart cart = emptyCart();
        addToCart(cart, phone, 1);

        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(buyer));
        when(addressRepository.findById(9L)).thenReturn(Optional.of(strangersAddress));
        lenient().when(cartService.getCart(EMAIL)).thenReturn(cart);

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 9L))
                .isInstanceOf(SecurityException.class);

        verify(orderRepository, never()).save(any());
        verify(productRepository, never()).save(any());
        assertThat(phone.getStockQuantity()).isEqualTo(10);
    }

    // =====================================================
    // checkout: validation
    // =====================================================

    @Test
    void checkout_emptyCart_throwsBadRequest() {
        givenCheckoutPrerequisites(emptyCart());

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 5L))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Cart is empty");

        verify(orderRepository, never()).save(any());
        verify(cartService, never()).clearCart(anyString());
    }

    @Test
    void checkout_oneItemOutOfStock_throwsAndChangesNothing() {
        laptop.setStockQuantity(1);
        Cart cart = emptyCart();
        addToCart(cart, phone, 2);   // fine
        addToCart(cart, laptop, 2);  // only 1 left
        givenCheckoutPrerequisites(cart);

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 5L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Laptop");

        // All-or-nothing: the phone line was valid, but its stock must stay untouched.
        assertThat(phone.getStockQuantity()).isEqualTo(10);
        assertThat(laptop.getStockQuantity()).isEqualTo(1);
        verify(orderRepository, never()).save(any());
        verify(productRepository, never()).save(any());
        verify(cartService, never()).clearCart(anyString());
    }

    // =====================================================
    // checkout: success with several lines
    // =====================================================

    @Test
    void checkout_twoProducts_snapshotsPricesDecrementsStockAndClearsCart() {
        phone.setId(1L);
        laptop.setId(2L);
        Cart cart = emptyCart();
        addToCart(cart, phone, 2);   // 2 x 500
        addToCart(cart, laptop, 1);  // 1 x 4000
        givenCheckoutPrerequisites(cart);
        when(productRepository.decrementStock(anyLong(), anyInt())).thenReturn(1);
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        Order order = orderService.checkout(EMAIL, 5L);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getTotalAmount()).isEqualByComparingTo("5000");
        assertThat(order.getItems()).hasSize(2);
        verify(productRepository).decrementStock(1L, 2);   // phone, quantity 2
        verify(productRepository).decrementStock(2L, 1);   // laptop, quantity 1
        verify(cartService).clearCart(EMAIL);

        // Price snapshot: a later price change must not touch past orders.
        phone.setPrice(new BigDecimal("999"));
        assertThat(order.getItems().get(0).getPriceAtPurchase()).isEqualByComparingTo("500");
    }

    @Test
    void checkout_stockTakenByAnotherBuyerMeanwhile_throwsAndDoesNotSaveOrder() {
        // The early stock check passes (10 >= 2), but between that check and the
        // update another buyer took the stock, so the atomic decrement updates 0 rows.
        phone.setId(1L);
        Cart cart = emptyCart();
        addToCart(cart, phone, 2);
        givenCheckoutPrerequisites(cart);
        when(productRepository.decrementStock(1L, 2)).thenReturn(0);

        assertThatThrownBy(() -> orderService.checkout(EMAIL, 5L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Phone");

        verify(orderRepository, never()).save(any());
        verify(cartService, never()).clearCart(anyString());
    }

    // =====================================================
    // updateStatus: the state machine
    // =====================================================

    @Test
    void updateStatus_orderNotFound_throws() {
        when(orderRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.updateStatus(1L, OrderStatus.PAID))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Order not found");
    }

    @ParameterizedTest(name = "{0} -> {1} is allowed")
    @CsvSource({
            "PENDING,PAID",
            "PENDING,CANCELLED",
            "PAID,SHIPPED",
            "PAID,CANCELLED",
            "SHIPPED,DELIVERED"
    })
    void updateStatus_validTransition_savesNewStatus(OrderStatus from, OrderStatus to) {
        Order order = Order.builder().id(1L).user(buyer).status(from).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.updateStatus(1L, to);

        assertThat(result.getStatus()).isEqualTo(to);
    }

    @ParameterizedTest(name = "{0} -> {1} is rejected")
    @CsvSource({
            "PENDING,SHIPPED",
            "PENDING,DELIVERED",
            "PAID,PENDING",
            "PAID,DELIVERED",
            "SHIPPED,PENDING",
            "SHIPPED,CANCELLED",
            "DELIVERED,PENDING",
            "DELIVERED,PAID",
            "DELIVERED,SHIPPED",
            "DELIVERED,CANCELLED",
            "CANCELLED,PENDING",
            "CANCELLED,PAID",
            "CANCELLED,DELIVERED"
    })
    void updateStatus_invalidTransition_throwsAndDoesNotSave(OrderStatus from, OrderStatus to) {
        Order order = Order.builder().id(1L).user(buyer).status(from).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateStatus(1L, to))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot transition order from " + from + " to " + to);

        assertThat(order.getStatus()).isEqualTo(from);
        verify(orderRepository, never()).save(any());
    }

    // =====================================================
    // reads and ownership
    // =====================================================

    @Test
    void getById_ownOrder_returnsIt() {
        Order order = Order.builder().id(1L).user(buyer).status(OrderStatus.PENDING).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThat(orderService.getById(EMAIL, 1L)).isSameAs(order);
    }

    @Test
    void getById_anotherUsersOrder_throwsSecurityException() {
        Order order = Order.builder().id(1L).user(buyer).status(OrderStatus.PENDING).build();
        when(orderRepository.findById(1L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.getById("stranger@test.com", 1L))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void getById_orderNotFound_throws() {
        when(orderRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getById(EMAIL, 1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Order not found");
    }

    @Test
    void getOrdersForUser_returnsOnlyThatUsersOrders() {
        Order order = Order.builder().id(1L).user(buyer).status(OrderStatus.PENDING).build();
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(buyer));
        when(orderRepository.findByUserId(1L)).thenReturn(List.of(order));

        assertThat(orderService.getOrdersForUser(EMAIL)).containsExactly(order);
    }

    @Test
    void getOrdersForUser_userNotFound_throws() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrdersForUser(EMAIL))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");
    }
}