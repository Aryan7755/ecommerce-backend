package com.aryan.ecommerce_backend.cart.service;

import com.aryan.ecommerce_backend.cart.entity.Cart;
import com.aryan.ecommerce_backend.cart.entity.CartItem;
import com.aryan.ecommerce_backend.cart.repository.CartItemRepository;
import com.aryan.ecommerce_backend.cart.repository.CartRepository;
import com.aryan.ecommerce_backend.exception.ResourceNotFoundException;
import com.aryan.ecommerce_backend.product.entity.Product;
import com.aryan.ecommerce_backend.product.repository.ProductRepository;
import com.aryan.ecommerce_backend.user.entity.User;
import com.aryan.ecommerce_backend.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CartServiceEdgeCaseTest {

    private static final String EMAIL = "user@test.com";

    @Mock private CartRepository cartRepository;
    @Mock private CartItemRepository cartItemRepository;
    @Mock private ProductRepository productRepository;
    @Mock private UserRepository userRepository;

    @InjectMocks private CartService cartService;

    private User user;
    private Cart cart;
    private Product phone; // stock = 5

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Test User").email(EMAIL).build();
        cart = Cart.builder().id(1L).user(user).build();
        phone = Product.builder().id(7L).name("Phone")
                .price(new BigDecimal("500")).stockQuantity(5).build();
    }

    // ---------- helpers ----------

    private void givenUserWithExistingCart() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(cart));
    }

    private void givenSaveReturnsArgument() {
        when(cartRepository.save(any(Cart.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private CartItem addItemToCart(long itemId, Product product, int quantity) {
        CartItem item = CartItem.builder().cart(cart).product(product).quantity(quantity).build();
        ReflectionTestUtils.setField(item, "id", itemId);
        cart.getItems().add(item);
        return item;
    }

    // ---------- getCart ----------

    @Test
    void getCart_userNotFound_throwsResourceNotFound() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> cartService.getCart(EMAIL))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("User not found");
    }

    @Test
    void getCart_noCartYet_createsAndSavesOne() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.empty());
        givenSaveReturnsArgument();

        Cart result = cartService.getCart(EMAIL);

        assertThat(result.getUser()).isSameAs(user);
        verify(cartRepository).save(any(Cart.class));
    }

    // ---------- addItem ----------

    @Test
    void addItem_productNotFound_throwsAndSavesNothing() {
        givenUserWithExistingCart();
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> cartService.addItem(EMAIL, 99L, 1))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Product not found");

        verify(cartRepository, never()).save(any());
    }

    @Test
    void addItem_quantityAboveStock_throwsAndSavesNothing() {
        givenUserWithExistingCart();
        when(productRepository.findById(7L)).thenReturn(Optional.of(phone));

        assertThatThrownBy(() -> cartService.addItem(EMAIL, 7L, 6)) // stock is 5
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Insufficient stock");

        verify(cartRepository, never()).save(any());
        assertThat(cart.getItems()).isEmpty();
    }

    @Test
    void addItem_newProduct_addsLineToCart() {
        givenUserWithExistingCart();
        when(productRepository.findById(7L)).thenReturn(Optional.of(phone));
        when(cartItemRepository.findByCartIdAndProductId(1L, 7L)).thenReturn(Optional.empty());
        givenSaveReturnsArgument();

        Cart result = cartService.addItem(EMAIL, 7L, 2);

        assertThat(result.getItems()).hasSize(1);
        assertThat(result.getItems().get(0).getProduct()).isSameAs(phone);
        assertThat(result.getItems().get(0).getQuantity()).isEqualTo(2);
    }

    @Test
    void addItem_productAlreadyInCart_addsToExistingQuantity() {
        CartItem existing = addItemToCart(10L, phone, 2);
        givenUserWithExistingCart();
        when(productRepository.findById(7L)).thenReturn(Optional.of(phone));
        when(cartItemRepository.findByCartIdAndProductId(1L, 7L)).thenReturn(Optional.of(existing));
        givenSaveReturnsArgument();

        cartService.addItem(EMAIL, 7L, 2);

        assertThat(existing.getQuantity()).isEqualTo(4);
        assertThat(cart.getItems()).hasSize(1); // no duplicate line
    }

    @Test
    void addItem_combinedQuantityAboveStock_throwsAndKeepsOldQuantity() {
        // 4 in cart + 2 more = 6, stock is 5. Each number alone is fine; only the sum breaks the limit.
        CartItem existing = addItemToCart(10L, phone, 4);
        givenUserWithExistingCart();
        when(productRepository.findById(7L)).thenReturn(Optional.of(phone));
        when(cartItemRepository.findByCartIdAndProductId(1L, 7L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> cartService.addItem(EMAIL, 7L, 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Insufficient stock");

        assertThat(existing.getQuantity()).isEqualTo(4);
        verify(cartRepository, never()).save(any());
    }

    // ---------- updateQuantity ----------

    @Test
    void updateQuantity_unknownItem_throwsResourceNotFound() {
        givenUserWithExistingCart();

        assertThatThrownBy(() -> cartService.updateQuantity(EMAIL, 99L, 1))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Cart item not found");
    }

    @Test
    void updateQuantity_aboveStock_throwsAndKeepsOldQuantity() {
        CartItem item = addItemToCart(10L, phone, 1);
        givenUserWithExistingCart();

        assertThatThrownBy(() -> cartService.updateQuantity(EMAIL, 10L, 6)) // stock is 5
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Insufficient stock");

        assertThat(item.getQuantity()).isEqualTo(1);
        verify(cartRepository, never()).save(any());
    }

    @Test
    void updateQuantity_withinStock_updatesAndSaves() {
        CartItem item = addItemToCart(10L, phone, 1);
        givenUserWithExistingCart();
        givenSaveReturnsArgument();

        cartService.updateQuantity(EMAIL, 10L, 3);

        assertThat(item.getQuantity()).isEqualTo(3);
        verify(cartRepository).save(cart);
    }

    // ---------- removeItem / clearCart ----------

    @Test
    void removeItem_existingItem_removesIt() {
        addItemToCart(10L, phone, 1);
        givenUserWithExistingCart();

        cartService.removeItem(EMAIL, 10L);

        assertThat(cart.getItems()).isEmpty();
        verify(cartRepository).save(cart);
    }

    @Test
    void removeItem_unknownItem_leavesCartUntouched() {
        // Documents current behaviour: removing an id that isn't there is silent (no 404).
        addItemToCart(10L, phone, 1);
        givenUserWithExistingCart();

        cartService.removeItem(EMAIL, 99L);

        assertThat(cart.getItems()).hasSize(1);
    }

    @Test
    void clearCart_removesEveryItem() {
        Product laptop = Product.builder().id(8L).name("Laptop")
                .price(new BigDecimal("4000")).stockQuantity(3).build();
        addItemToCart(10L, phone, 1);
        addItemToCart(11L, laptop, 1);
        givenUserWithExistingCart();

        cartService.clearCart(EMAIL);

        assertThat(cart.getItems()).isEmpty();
        verify(cartRepository).save(cart);
    }
}