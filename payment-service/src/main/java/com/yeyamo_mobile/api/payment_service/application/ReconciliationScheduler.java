package com.yeyamo_mobile.api.payment_service.application;import org.springframework.scheduling.annotation.Scheduled;import org.springframework.stereotype.Component;// R2 lot B : rien a traiter tant que les paiements sont fermes. Le bean n'est pas
// cree, donc la tache ne se declenche pas toutes les 30 secondes pour rien.
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
        name = "yeyamo.payments.enabled", havingValue = "true")
@Component public class ReconciliationScheduler{private final AdminPaymentService service;public ReconciliationScheduler(AdminPaymentService s){service=s;}@Scheduled(fixedDelayString="${payment.reconciliation.delay-ms:30000}")public void process(){service.processQueued();}}
