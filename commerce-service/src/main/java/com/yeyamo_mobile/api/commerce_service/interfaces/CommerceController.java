package com.yeyamo_mobile.api.commerce_service.interfaces;
import com.yeyamo_mobile.api.commerce_service.application.*;import com.yeyamo_mobile.api.commerce_service.persistence.*;import jakarta.validation.*;import jakarta.validation.constraints.*;import com.yeyamo.security.hardening.payments.PaymentFeature;
import com.yeyamo.security.hardening.payments.RequiresPayments;
import org.springframework.web.bind.annotation.*;import org.springframework.security.core.*;import java.math.*;import java.util.*;import static com.yeyamo_mobile.api.commerce_service.domain.CommerceTypes.*;
@RestController @RequestMapping("/api/v1/commerce")public class CommerceController{private final CommerceService service;public CommerceController(CommerceService s){service=s;}
 public record LineRequest(@NotBlank String productId,String description,@Min(1)int quantity,@Deprecated BigDecimal unitPrice){}
 public record CreateRequest(@Deprecated String partnerId,@NotBlank String sourceEntityId,@NotNull ProductType productType,@Deprecated String currency,@NotEmpty List<@Valid LineRequest>lines,String offerId,String promotionCode,@Deprecated BigDecimal tax,@Deprecated BigDecimal serviceFee,@NotBlank @Pattern(regexp="mtn|orange|moov|airtel|mpesa|wave|free|tmoney|afrimoney") String operator,@NotBlank @Pattern(regexp="[A-Z]{2}") String country,@NotBlank @Pattern(regexp="\\+[1-9]\\d{1,14}") String phoneNumber){}

 // R2 lot B : operateur, pays et numero sont @NotBlank sur CreateRequest --
 // cette route est un encaissement, sans variante gratuite. 409 PAYMENTS_DISABLED.
 @RequiresPayments(PaymentFeature.CASH_IN)
 @PostMapping("/orders")public CommerceOrder create(@Valid@RequestBody CreateRequest r,@RequestHeader("Idempotency-Key")String key,Authentication a){int quantity=r.lines().stream().mapToInt(LineRequest::quantity).sum();return service.create(new CommerceService.Create(a.getName(),r.partnerId(),r.sourceEntityId(),r.productType(),r.currency(),r.lines().stream().map(x->new CommerceService.Line(x.productId(),x.description(),x.quantity(),x.unitPrice())).toList(),r.offerId(),r.promotionCode(),r.tax(),r.serviceFee(),new CommerceService.CashInDetails(r.operator(),r.country(),r.phoneNumber())),key);}
 @GetMapping("/orders/me")public List<CommerceOrder>mine(Authentication a){return service.mine(a.getName());}
 public record RefundRequest(@NotNull@DecimalMin("0.01")BigDecimal amount,@NotBlank String reason){}

 // R2 lot B : rembourser passe par l'agregateur autant qu'encaisser.
 @RequiresPayments(PaymentFeature.CASH_IN)
 @PostMapping("/orders/{orderId}/refunds")public CommerceRefund refund(@PathVariable UUID orderId,@Valid@RequestBody RefundRequest r,@RequestHeader("Idempotency-Key")String key,Authentication a){return service.refund(orderId,a.getName(),r.amount(),key,r.reason());}
 @GetMapping("/admin/ledger/{partnerId}")public List<LedgerEntry>ledger(@PathVariable String partnerId){return service.ledger(partnerId);}
 @GetMapping("/admin/ledger/{partnerId}/balance/{currency}")public Map<String,Object>balance(@PathVariable String partnerId,@PathVariable String currency){return Map.of("partnerId",partnerId,"currency",currency,"balance",service.balance(partnerId,currency));}
 public record AdjustmentRequest(UUID orderId,@NotNull BigDecimal amount,@Pattern(regexp="[A-Z]{3}")String currency,@NotBlank String reason){}
 @PostMapping("/admin/ledger/{partnerId}/adjustments")public LedgerEntry adjustment(@PathVariable String partnerId,@Valid@RequestBody AdjustmentRequest r,@RequestHeader("Idempotency-Key")String key,Authentication a){return service.adjustment(partnerId,r.orderId(),r.amount(),r.currency(),key,a.getName(),r.reason());}
 public record MovementRequest(UUID orderId,@NotNull LedgerType type,@NotNull BigDecimal amount,@Pattern(regexp="[A-Z]{3}")String currency,@NotBlank String reason){}
 @PostMapping("/admin/ledger/{partnerId}/movements")public LedgerEntry movement(@PathVariable String partnerId,@Valid@RequestBody MovementRequest r,@RequestHeader("Idempotency-Key")String key,Authentication a){return service.movement(partnerId,r.orderId(),r.type(),r.amount(),r.currency(),key,a.getName(),r.reason());}
}
