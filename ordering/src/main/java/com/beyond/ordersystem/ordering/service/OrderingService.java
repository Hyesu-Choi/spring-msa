package com.beyond.ordersystem.ordering.service;

import com.beyond.ordersystem.common.service.SseAlarmService;
import com.beyond.ordersystem.ordering.domain.OrderDetail;
import com.beyond.ordersystem.ordering.domain.Ordering;
import com.beyond.ordersystem.ordering.dtos.OrderCreateDto;
import com.beyond.ordersystem.ordering.dtos.OrderListDto;
import com.beyond.ordersystem.ordering.dtos.ProductDto;
import com.beyond.ordersystem.ordering.feignclients.ProductFeignClient;
import com.beyond.ordersystem.ordering.repository.OrderDetailRepository;
import com.beyond.ordersystem.ordering.repository.OrderingRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.*;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.stream.Collectors;


@Service
@Transactional
public class OrderingService {
    private final OrderingRepository orderingRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final SseAlarmService sseAlarmService;
    private final RestTemplate restTemplate;
    private final ProductFeignClient  productFeignClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    public OrderingService(OrderingRepository orderingRepository, OrderDetailRepository orderDetailRepository, SseAlarmService sseAlarmService, RestTemplate restTemplate, ProductFeignClient productFeignClient, KafkaTemplate<String, Object> kafkaTemplate) {
        this.orderingRepository = orderingRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.sseAlarmService = sseAlarmService;
        this.restTemplate = restTemplate;
        this.productFeignClient = productFeignClient;
        this.kafkaTemplate = kafkaTemplate;
    }

//    restTemplate을 활용한 동기적 통신 방법
    public Long create(List<OrderCreateDto> orderCreateDtoList, String email) {
        Ordering ordering = Ordering.builder()
                .memberEmail(email)
                .build();

        orderingRepository.save(ordering);

        for (OrderCreateDto dto : orderCreateDtoList) {
//            1.재고조회 요청(동기요청-http 요청)
//            http://localhost:8080/product-service : apigateway을 통한 호출
//            http://product-service : eureka에게 질의 후 product-service 직접 호출
            String endpoint1 = "http://product-service/product/detail/" + dto.getProductId();
            HttpHeaders headers = new HttpHeaders();
//            httpEntity : header + body
            HttpEntity<String> httpEntity = new HttpEntity<>(headers);
            ResponseEntity<ProductDto> responseEntity =  restTemplate.exchange(endpoint1, HttpMethod.GET, httpEntity, ProductDto.class);
            ProductDto product = responseEntity.getBody();
            if(product.getStockQuantity() < dto.getProductCount()) {
                throw new IllegalArgumentException("재고가 부족합니다.");
            }
//            2. 주문 발생
            OrderDetail orderDetail = OrderDetail.builder()
                    .ordering(ordering)
                    .productName(product.getName())
                    .productId(dto.getProductId())
                    .quantity(dto.getProductCount())
                    .build();
            orderDetailRepository.save(orderDetail);

//            3. 재고 감소 요청(동기-http요청 /비동기-이벤트기반 모두 가능)
            String endpoint2 = "http://product-service/product/updatestock";
            HttpHeaders headers2 = new HttpHeaders();
            headers2.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<OrderCreateDto> httpEntity2 = new HttpEntity<>(dto, headers2);
           restTemplate.exchange(endpoint2, HttpMethod.PUT, httpEntity2, Void.class);
        }
        return ordering.getId();
    }

//    feign 라이브러리를 활용한 동기적 통신 방법(이게 코드가 더 깔끔해서 추천)
    public Long createFeign(List<OrderCreateDto> orderCreateDtoList, String email) {
        Ordering ordering = Ordering.builder()
                .memberEmail(email)
                .build();

        orderingRepository.save(ordering);

        for (OrderCreateDto dto : orderCreateDtoList) {
            ProductDto product = productFeignClient.getProductById(dto.getProductId());
            if(product.getStockQuantity() < dto.getProductCount()) {
                throw new IllegalArgumentException("재고가 부족합니다.");
            }
            OrderDetail orderDetail = OrderDetail.builder()
                    .ordering(ordering)
                    .productName(product.getName())
                    .productId(dto.getProductId())
                    .quantity(dto.getProductCount())
                    .build();
            orderDetailRepository.save(orderDetail);

//            feign을 사용한 동기적 재고감소 요청
//            productFeignClient.updateStockQuantity(dto);

//            kafka를 활용한 비동기적 재고감소 요청 : 성능은 이게 빠름..이렇게 하면 보상트랜잭션 처리해야해서 코드 짜기 까다로워짐.
            kafkaTemplate.send("stock-update-topic", dto);
        }
        return ordering.getId();
    }


    @Transactional(readOnly = true)
    public List<OrderListDto> findAll() {
        return orderingRepository.findAll().stream().map(o -> OrderListDto.fromEntity(o)).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<OrderListDto> myorders(String email) {
        return orderingRepository.findAllByMemberEmail(email).stream().map(o -> OrderListDto.fromEntity(o)).collect(Collectors.toList());
    }

}
