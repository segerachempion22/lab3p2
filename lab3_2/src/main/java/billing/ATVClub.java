package billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import exception.DuplicateSubscriptionException;
import exception.InsufficientFundsException;
import exception.InvalidEmailException;
import exception.PromoCodeExpiredException;
import exception.SubscriptionNotFoundException;
import model.ATV;
import servise.NotificationService;

@RequiredArgsConstructor
public final class ATVClub {
  private final Map<String, ATV> database = new HashMap<>();
  @NonNull
  private final NotificationService notificationService;
  private static int totalOrdersCount;
  private static BigDecimal totalRevenue = new BigDecimal("0.00");

  private String validateEmail(String email) {
    if (email == null || !email.matches("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}")) {
      throw new InvalidEmailException("Некорректный email: " + email);
    }
    return email.toLowerCase(Locale.ROOT);
  }

  public void registerRental(String email, ATV rental) throws DuplicateSubscriptionException {
    String key = validateEmail(email);
    if (rental == null) {
      throw new IllegalArgumentException("Аренда не должна быть null");
    }
    if (database.containsKey(key) || database.containsValue(rental)) {
      throw new DuplicateSubscriptionException("Email или аренда уже зарегистрированы: " + email);
    }
    database.put(key, rental);
  }

  public ATV findRental(String email) throws SubscriptionNotFoundException {
    ATV rental = database.get(validateEmail(email));
    if (rental == null) {
      throw new SubscriptionNotFoundException("Аренда для " + email + " не найдена в ATVClub");
    }
    return rental;
  }

  public void processPaymentByEmail(String email) throws SubscriptionNotFoundException,
      PromoCodeExpiredException, InsufficientFundsException {
    String key = validateEmail(email);
    ATV rental = findRental(key);
    BigDecimal price = rental.calculateBillingPrice();
    rental.debit(price);
    totalOrdersCount++;
    totalRevenue = totalRevenue.add(price);
    notificationService.sendNotification("Оплачена аренда: " + price + " руб.", key);
  }

  public Map<String, ATV> getDatabase() {
    return Map.copyOf(database);
  }

  private BigDecimal calculatePrice(ATV rental) {
    try {
      return rental.calculateBillingPrice();
    } catch (PromoCodeExpiredException e) {
      throw new IllegalStateException("Нельзя рассчитать аналитику: " + e.getMessage(), e);
    }
  }

  public List<ATV> findVipClients(BigDecimal minAmount) {
    if (minAmount == null || minAmount.signum() < 0) {
      throw new IllegalArgumentException("Порог должен быть неотрицательным");
    }
    return database.values().stream()
        .filter(rental -> calculatePrice(rental).compareTo(minAmount) > 0)
        .toList();
  }

  public BigDecimal calculateTotalRevenue() {
    double total = database.values().stream()
        .map(this::calculatePrice)
        .mapToDouble(BigDecimal::doubleValue)
        .sum();
    return BigDecimal.valueOf(total).setScale(2, RoundingMode.HALF_UP);
  }

  public long countByPlan(String tariff) {
    if (tariff == null) {
      throw new IllegalArgumentException("Тариф не должен быть null");
    }
    return database.values().stream()
        .filter(rental -> rental.getTariff().equalsIgnoreCase(tariff))
        .count();
  }

  public Map<String, List<ATV>> groupSubscriptionsByPlan() {
    return database.values().stream()
        .collect(Collectors.groupingBy(ATV::getTariff));
  }

  public int getRegisteredCount() {
    return database.size();
  }

  public static int getTotalOrdersCount() {
    return totalOrdersCount;
  }

  public static BigDecimal getTotalRevenue() {
    return totalRevenue;
  }

  public static void printGlobalStats() {
    System.out.println("Оплат: " + totalOrdersCount + "; выручка: " + totalRevenue + " руб.");
  }
}
