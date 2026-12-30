package com.safora.services;

import com.safora.common.ApiException;
import com.safora.shops.Shop;
import com.safora.shops.ShopRepository;
import com.safora.shops.ShopStatus;
import com.safora.shops.ShopType;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class CatalogService {

    private final ShopRepository shopRepository;
    private final ServiceRepository serviceRepository;
    private final ServicePriceRepository servicePriceRepository;

    public CatalogService(ShopRepository shopRepository,
                          ServiceRepository serviceRepository,
                          ServicePriceRepository servicePriceRepository) {
        this.shopRepository = shopRepository;
        this.serviceRepository = serviceRepository;
        this.servicePriceRepository = servicePriceRepository;
    }

    @Transactional
    public ServiceDtos.ServiceResponse createService(UUID ownerId, UUID shopId,
                                                     ServiceDtos.CreateServiceRequest request) {
        Shop shop = requireOwnedShop(shopId, ownerId);
        validateVehicleRestrictions(shop.getShopType(), request.type(), request.prices());

        if (request.type() != ServiceType.CUSTOM
                && serviceRepository.existsByShopIdAndTypeAndActiveTrue(shopId, request.type())) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT",
                    "An active " + request.type() + " service already exists for this shop.");
        }

        Instant now = Instant.now();
        ServiceEntity entity = new ServiceEntity(
                shopId, request.name().trim(), request.type(), trimOrNull(request.description()), now);
        serviceRepository.save(entity);

        List<ServicePrice> prices = request.prices().stream()
                .map(p -> new ServicePrice(entity.getId(), p.vehicleType(), p.pricePaise(), p.durationMin(), now))
                .toList();
        servicePriceRepository.saveAll(prices);

        return new ServiceDtos.ServiceResponse(
                entity.getId(), entity.getName(), entity.getType(), entity.getDescription(), entity.isActive(),
                prices.stream().map(ServiceDtos.PriceResponse::from).toList()
        );
    }

    @Transactional
    public ServiceDtos.ServiceResponse updateService(UUID ownerId, UUID shopId, UUID serviceId,
                                                     ServiceDtos.UpdateServiceRequest request) {
        Shop shop = requireOwnedShopForUpdate(shopId, ownerId);
        ServiceEntity entity = serviceRepository.findByIdAndShopId(serviceId, shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Service not found."));

        validateVehicleRestrictions(shop.getShopType(), entity.getType(), request.prices());

        Instant now = Instant.now();
        boolean active = request.active() == null ? entity.isActive() : request.active();
        entity.update(request.name().trim(), trimOrNull(request.description()), active, now);
        serviceRepository.save(entity);

        servicePriceRepository.deleteByServiceId(serviceId);
        servicePriceRepository.flush();
        List<ServicePrice> prices = request.prices().stream()
                .map(p -> new ServicePrice(serviceId, p.vehicleType(), p.pricePaise(), p.durationMin(), now))
                .toList();
        servicePriceRepository.saveAll(prices);
        servicePriceRepository.flush();

        assertMandatoryRatesPreservedIfLive(shop);

        return new ServiceDtos.ServiceResponse(
                entity.getId(), entity.getName(), entity.getType(), entity.getDescription(), entity.isActive(),
                prices.stream().map(ServiceDtos.PriceResponse::from).toList()
        );
    }

    @Transactional
    public void deactivateService(UUID ownerId, UUID shopId, UUID serviceId) {
        Shop shop = requireOwnedShopForUpdate(shopId, ownerId);
        ServiceEntity entity = serviceRepository.findByIdAndShopId(serviceId, shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Service not found."));
        entity.deactivate(Instant.now());
        serviceRepository.saveAndFlush(entity);

        assertMandatoryRatesPreservedIfLive(shop);
    }

    private void assertMandatoryRatesPreservedIfLive(Shop shop) {
        if ((shop.getStatus() == ShopStatus.APPROVED || shop.getStatus() == ShopStatus.SUSPENDED)
                && !hasMandatoryRates(shop.getId(), shop.getShopType())) {
            throw new ApiException(HttpStatus.CONFLICT, "MANDATORY_RATES_REQUIRED",
                    "Cannot remove mandatory rates for an " + shop.getStatus() + " shop.");
        }
    }

    @Transactional(readOnly = true)
    public List<ServiceDtos.ServiceResponse> listActiveServicesForShop(UUID shopId) {
        return toServiceResponses(serviceRepository.findByShopIdAndActiveTrueOrderByCreatedAtAsc(shopId));
    }

    @Transactional(readOnly = true)
    public List<ServiceDtos.ServiceResponse> listAllServicesForShop(UUID shopId) {
        return toServiceResponses(serviceRepository.findByShopIdOrderByCreatedAtAsc(shopId));
    }

    private List<ServiceDtos.ServiceResponse> toServiceResponses(List<ServiceEntity> services) {
        if (services.isEmpty()) {
            return List.of();
        }
        List<UUID> serviceIds = services.stream().map(ServiceEntity::getId).toList();
        Map<UUID, List<ServicePrice>> pricesByService = servicePriceRepository.findByServiceIdIn(serviceIds).stream()
                .collect(Collectors.groupingBy(ServicePrice::getServiceId));
        return services.stream()
                .map(s -> new ServiceDtos.ServiceResponse(
                        s.getId(), s.getName(), s.getType(), s.getDescription(), s.isActive(),
                        pricesByService.getOrDefault(s.getId(), List.of()).stream()
                                .map(ServiceDtos.PriceResponse::from).toList()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public boolean hasMandatoryRates(UUID shopId, ShopType shopType) {
        List<ServiceEntity> activeServices = serviceRepository.findByShopIdAndActiveTrueOrderByCreatedAtAsc(shopId);
        if (activeServices.isEmpty()) {
            return false;
        }
        Map<ServiceType, Set<VehicleType>> coverage = new HashMap<>();
        List<UUID> serviceIds = activeServices.stream().map(ServiceEntity::getId).toList();
        Map<UUID, List<ServicePrice>> pricesByService = servicePriceRepository.findByServiceIdIn(serviceIds).stream()
                .collect(Collectors.groupingBy(ServicePrice::getServiceId));

        for (ServiceEntity s : activeServices) {
            Set<VehicleType> vehicles = pricesByService.getOrDefault(s.getId(), List.of()).stream()
                    .map(ServicePrice::getVehicleType)
                    .collect(Collectors.toSet());
            coverage.computeIfAbsent(s.getType(), k -> EnumSet.noneOf(VehicleType.class)).addAll(vehicles);
        }

        boolean bikeOk = coverage.getOrDefault(ServiceType.BIKE_WASH, Set.of()).contains(VehicleType.BIKE);
        Set<VehicleType> requiredCars = EnumSet.of(VehicleType.HATCHBACK, VehicleType.SEDAN, VehicleType.SUV);
        boolean carNormalOk = coverage.getOrDefault(ServiceType.CAR_NORMAL, Set.of()).containsAll(requiredCars);
        boolean carPremiumOk = coverage.getOrDefault(ServiceType.CAR_PREMIUM, Set.of()).containsAll(requiredCars);

        return switch (shopType) {
            case BIKE -> bikeOk;
            case CAR -> carNormalOk && carPremiumOk;
            case BOTH -> bikeOk && carNormalOk && carPremiumOk;
        };
    }

    private void validateVehicleRestrictions(ShopType shopType, ServiceType serviceType,
                                             List<ServiceDtos.PriceInput> prices) {
        Set<VehicleType> shopAllowed = shopType.allowedVehicleTypes();
        Set<VehicleType> seen = new HashSet<>();

        for (ServiceDtos.PriceInput price : prices) {
            VehicleType v = price.vehicleType();
            if (!seen.add(v)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                        "Duplicate vehicle type in prices: " + v);
            }
            if (!shopAllowed.contains(v)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_SERVICE",
                        "Vehicle type " + v + " is not served by a " + shopType + " shop.");
            }
            switch (serviceType) {
                case BIKE_WASH -> {
                    if (v != VehicleType.BIKE) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_SERVICE",
                                "BIKE_WASH supports only BIKE.");
                    }
                }
                case CAR_NORMAL, CAR_PREMIUM -> {
                    if (v == VehicleType.BIKE) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VEHICLE_SERVICE",
                                serviceType + " supports only HATCHBACK, SEDAN, and SUV.");
                    }
                }
                case CUSTOM -> {
                    // Already validated against shopAllowed above.
                }
            }
        }
    }

    private Shop requireOwnedShop(UUID shopId, UUID ownerId) {
        Shop shop = shopRepository.findById(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        return shop;
    }

    private Shop requireOwnedShopForUpdate(UUID shopId, UUID ownerId) {
        Shop shop = shopRepository.findByIdForUpdate(shopId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Shop not found."));
        if (!shop.getOwnerId().equals(ownerId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You do not own this shop.");
        }
        return shop;
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
