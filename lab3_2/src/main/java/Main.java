import billing.ATVClub;
import exception.DuplicateSubscriptionException;
import exception.InsufficientFundsException;
import exception.InvalidSubscriptionException;
import exception.PromoCodeExpiredException;
import exception.SubscriptionNotFoundException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import model.ATV;
import model.CorporateATV;
import model.ProtectiveGear;
import model.PromoCode;
import model.UserATV;
import net.datafaker.Faker;
import servise.impl.EmailNotification;

public final class Main {
  private Main() {}

  public static void main(String[] args) throws DuplicateSubscriptionException {
    ATVClub club = new ATVClub(new EmailNotification());
    generateTestUsers(club, 50);

    System.out.println("=== АНАЛИТИКА STREAM API ===");
    System.out.println("Всего записей в базе: " + club.getDatabase().size());
    System.out.println("Общая прогнозируемая выручка: " + club.calculateTotalRevenue() + " руб.");
    System.out.println("Количество аренд Monster-Track: " + club.countByPlan("Monster-Track"));

    List<ATV> vipClients = club.findVipClients(new BigDecimal("3000"));
    System.out.println("VIP-клиентов (чек > 3000 руб.): " + vipClients.size());
    vipClients.stream().limit(5).forEach(rental -> System.out.printf(
        "  * %s [%s] — %s руб. (позиций экипировки: %d)%n",
        rental.getOwner(), rental.getTariff(), priceForDisplay(rental), rental.getAppliedGear().size()));

    System.out.println("Распределение по тарифам:");
    club.groupSubscriptionsByPlan().forEach((tariff, rentals) ->
        System.out.printf("  - %s: %d клиентов%n", tariff, rentals.size()));

    System.out.println("=== ПРОВЕРКА ОБРАБОТКИ ИСКЛЮЧЕНИЙ ===");
    try {
      String existingEmail = club.getDatabase().keySet().iterator().next();
      club.processPaymentByEmail(existingEmail);
      club.processPaymentByEmail("missing@atv.invalid");
    } catch (SubscriptionNotFoundException | PromoCodeExpiredException | InsufficientFundsException e) {
      System.out.println("Перехвачено проверяемое исключение: " + e.getMessage());
    } finally {
      System.out.println("Обработка оплаты завершена, программа продолжает работу");
    }
    try {
      UserATV.builder().owner("Проверка ошибки").basePrice(new BigDecimal("-500"))
          .tariff("Стандарт").balance(BigDecimal.ZERO).build();
    } catch (InvalidSubscriptionException e) {
      System.out.println("Перехвачено непроверяемое исключение: " + e.getMessage());
    }
    ATVClub.printGlobalStats();
    System.out.println("Все сценарии завершены без аварийного выхода");
  }

  private static BigDecimal priceForDisplay(ATV rental) {
    try {
      return rental.calculateBillingPrice();
    } catch (PromoCodeExpiredException e) {
      throw new IllegalStateException("Истек промокод сгенерированного клиента", e);
    }
  }

  public static void generateTestUsers(ATVClub club, int count)
      throws DuplicateSubscriptionException {
    if (club == null || count < 0) {
      throw new IllegalArgumentException("Нужны клуб и неотрицательное количество клиентов");
    }
    Faker faker = new Faker(Locale.forLanguageTag("ru"));
    Faker emailFaker = new Faker(Locale.ENGLISH);
    String[] tariffs = {"Стандарт", "Спорт", "Monster-Track"};
    String[] equipment = {"Шлем", "Защитный костюм", "Перчатки", "Защита колен", "Защита спины"};

    for (int i = 0; i < count; i++) {
      String email = i + "_" + emailFaker.internet().emailAddress();
      String tariff = tariffs[faker.random().nextInt(tariffs.length)];
      BigDecimal basePrice = BigDecimal.valueOf(faker.number().numberBetween(600, 1601));
      BigDecimal balance = new BigDecimal("1000000");
      ATV rental;
      if (i % 5 == 0) {
        rental = CorporateATV.builder().owner(faker.company().name()).basePrice(basePrice)
            .tariff(tariff).balance(balance)
            .activeVehiclesCount(faker.number().numberBetween(2, 15)).build();
      } else {
        rental = UserATV.builder().owner(faker.name().fullName()).basePrice(basePrice)
            .tariff(tariff).balance(balance).build();
      }

      int gearCount = faker.number().numberBetween(1, 4);
      for (int j = 0; j < gearCount; j++) {
        ProtectiveGear gear = ProtectiveGear.builder()
            .name(equipment[faker.random().nextInt(equipment.length)])
            .hourlyPrice(BigDecimal.valueOf(faker.number().numberBetween(50, 251))).build();
        rental.addGear(gear, faker.number().numberBetween(1, 5));
      }
      if (rental instanceof UserATV && faker.bool().bool()) {
        rental.addPromo(PromoCode.builder().code("ATV" + i)
            .discountPercent(BigDecimal.valueOf(faker.number().numberBetween(10, 31)))
            .expirationDate(LocalDate.now().plusDays(30)).build());
      }
      club.registerRental(email, rental);
    }
  }
}
