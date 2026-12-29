package com.safora.shops;

import com.safora.services.VehicleType;

import java.util.Set;

public enum ShopType {
    BIKE,
    CAR,
    BOTH;

    public Set<VehicleType> allowedVehicleTypes() {
        return switch (this) {
            case BIKE -> Set.of(VehicleType.BIKE);
            case CAR -> Set.of(VehicleType.HATCHBACK, VehicleType.SEDAN, VehicleType.SUV);
            case BOTH -> Set.of(VehicleType.BIKE, VehicleType.HATCHBACK, VehicleType.SEDAN, VehicleType.SUV);
        };
    }
}
