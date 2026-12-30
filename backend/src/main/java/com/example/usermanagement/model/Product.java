package com.example.usermanagement.model;

import java.io.Serializable;

// Redis' default JDK serializer requires Serializable; records do not get it automatically.
public record Product(int id, String name, double price) implements Serializable {}