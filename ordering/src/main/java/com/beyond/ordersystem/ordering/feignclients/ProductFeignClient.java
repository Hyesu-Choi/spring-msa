package com.beyond.ordersystem.ordering.feignclients;

import com.beyond.ordersystem.ordering.dtos.OrderCreateDto;
import com.beyond.ordersystem.ordering.dtos.ProductDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

// name 부분은 eureka에 등록된 application name을 의미
@FeignClient(name = "product-service")
public interface ProductFeignClient {
    @GetMapping("/product/detail/{id}")
    ProductDto getProductById(@PathVariable("id") Long id);

    @PutMapping("/product/updatestock")
    void updateStockQuantity(@RequestBody OrderCreateDto dto);

}
