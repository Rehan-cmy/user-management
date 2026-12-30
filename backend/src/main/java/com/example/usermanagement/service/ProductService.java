package com.example.usermanagement.service;

import com.example.usermanagement.model.Product;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

@Service
public class ProductService {

    @Cacheable("products")
    public Product getProduct(int id) throws InterruptedException {
        // Stands in for a slow database query so cache hits are visible in the timings.
        Thread.sleep(1000);
        return new Product(id, "Product " + id, 9.99 * id);
    }
}