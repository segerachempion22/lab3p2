package billing;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import servise.NotificationService;
import org.junit.jupiter.api.Test;
import exception.*;
import model.*;

class ATVClubTest {
  private BigDecimal money(String value) {
    return new BigDecimal(value);
  }

  private UserATV rental(String balance) {
    return new UserATV("Иван", money("1000"), money(balance));
  }

  @Test
  void allTariffsAndHourlyGear() throws Exception {
    String[] tariffs = {"Стандарт", "Спорт", "Monster-Track"};
    String[] expected = {"1600.00", "2100.00", "2700.00"};
    for (int i = 0; i < tariffs.length; i++) {
      UserATV user = new UserATV("Иван", money("1000"), tariffs[i], money("10000"));
      user.addGear(new ProtectiveGear("Шлем", money("100")), 2);
      user.addGear(new ProtectiveGear("Костюм", money("200")), 2);
      assertEquals(money(expected[i]), user.calculateBillingPrice());
    }
  }

  @Test
  void corporateGearIsChargedForEveryVehicle() {
    CorporateATV company = new CorporateATV("Клуб", money("1000"), "Спорт", money("10000"), 5);
    company.addGear(new ProtectiveGear("Шлем", money("100")), 2);
    company.addGear(new ProtectiveGear("Костюм", money("200")));
    assertEquals(money("9500.00"), company.calculateBillingPrice());
    assertThrows(IllegalArgumentException.class,
        () -> company.addPromo(new PromoCode("SALE", money("10"), LocalDate.now())));
  }

  @Test
  void discountsAreSequentialAndRoundedAtTheEnd() throws Exception {
    UserATV user = rental("1000");
    user.addPromo(new PromoCode("SALE10", money("10"), LocalDate.now()));
    user.addPromo(new PromoCode("SALE20", money("20"), LocalDate.now()));
    assertEquals(money("720.00"), user.calculateBillingPrice());
    assertThrows(IllegalArgumentException.class,
        () -> user.addPromo(new PromoCode("sale10", money("10"), LocalDate.now())));
    assertThrows(UnsupportedOperationException.class, () -> user.getAppliedPromos().clear());
    assertThrows(UnsupportedOperationException.class, () -> user.getAppliedGear().clear());
  }

  @Test
  void expirationIsInclusive() throws Exception {
    new PromoCode("TODAY", money("10"), LocalDate.now()).validateOn(LocalDate.now());
    assertThrows(PromoCodeExpiredException.class,
        () -> new PromoCode("OLD", money("10"), LocalDate.now().minusDays(1))
            .validateOn(LocalDate.now()));
  }

  @Test
  void invalidModelsAreRejected() {
    for (BigDecimal price : new BigDecimal[] {null, money("0"), money("-1")}) {
      assertThrows(InvalidSubscriptionException.class,
          () -> new UserATV("Иван", price, money("0")));
    }
    assertThrows(InvalidSubscriptionException.class,
        () -> new UserATV("  ", money("1"), money("0")));
    assertThrows(InvalidSubscriptionException.class,
        () -> new UserATV(null, money("1"), money("0")));
    assertThrows(InvalidSubscriptionException.class,
        () -> new UserATV("Иван", money("1"), "Нет", money("0")));
    assertThrows(InvalidSubscriptionException.class,
        () -> new CorporateATV("Клуб", money("1"), "Стандарт", money("0"), 0));
    assertThrows(InvalidSubscriptionException.class, () -> rental("-1"));
  }

  @Test
  void invalidPromosAndGearAreRejected() {
    for (String code : new String[] {null, "", "BAD CODE", "!"}) {
      assertThrows(InvalidPromoCodeException.class,
          () -> new PromoCode(code, money("10"), LocalDate.now()));
    }
    for (String discount : new String[] {"-1", "101"}) {
      assertThrows(InvalidPromoCodeException.class,
          () -> new PromoCode("SALE", money(discount), LocalDate.now()));
    }
    assertThrows(InvalidPromoCodeException.class,
        () -> new PromoCode("SALE", money("10"), null));
    UserATV user = rental("1000");
    assertThrows(IllegalArgumentException.class, () -> user.addPromo(null));
    assertThrows(IllegalArgumentException.class, () -> user.addGear(null));
    ProtectiveGear gear = new ProtectiveGear("Шлем", money("100"));
    assertThrows(IllegalArgumentException.class, () -> user.addGear(gear, 0));
    assertThrows(IllegalArgumentException.class, () -> gear.setHourlyPrice(money("-1")));
    assertEquals(money("100"), gear.getHourlyPrice());
  }

  @Test
  void duplicateAndInvalidEmailsDoNotOverwriteDatabase() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> {});
    UserATV original = rental("1000");
    club.registerRental("Ivan@example.com", original);
    assertThrows(DuplicateSubscriptionException.class,
        () -> club.registerRental("IVAN@example.com", rental("2000")));
    assertThrows(DuplicateSubscriptionException.class,
        () -> club.registerRental("second@example.com", original));
    for (String email : new String[] {null, "", "invalid", "x@y", "x@x.", "x @y.ru"}) {
      assertThrows(InvalidEmailException.class, () -> club.registerRental(email, rental("1000")));
    }
    assertThrows(IllegalArgumentException.class, () -> club.registerRental("null@example.com", null));
    assertSame(original, club.findRental("ivan@example.com"));
    assertEquals(1, club.getRegisteredCount());
    assertThrows(SubscriptionNotFoundException.class, () -> club.findRental("fake@example.com"));
  }

  @Test
  void paymentDebitsExactBalanceAndSendsReceipt() throws Exception {
    List<String> messages = new ArrayList<>();
    ATVClub club = new ATVClub((message, recipient) -> messages.add(recipient + message));
    UserATV user = rental("1000.00");
    club.registerRental("IVAN@example.com", user);
    int orders = ATVClub.getTotalOrdersCount();
    BigDecimal revenue = ATVClub.getTotalRevenue();
    club.processPaymentByEmail("ivan@example.com");
    assertEquals(money("0.00"), user.getBalance());
    assertEquals(orders + 1, ATVClub.getTotalOrdersCount());
    assertEquals(revenue.add(money("1000.00")), ATVClub.getTotalRevenue());
    assertEquals(1, messages.size());
    assertTrue(messages.get(0).contains("ivan@example.com"));
    assertThrows(InsufficientFundsException.class, () -> club.processPaymentByEmail("ivan@example.com"));
    assertEquals(1, messages.size());
  }

  @Test
  void failedPaymentsDoNotChangeBalanceOrStatistics() throws Exception {
    List<String> messages = new ArrayList<>();
    ATVClub club = new ATVClub((message, recipient) -> messages.add(message));
    UserATV user = rental("999");
    club.registerRental("ivan@example.com", user);
    int orders = ATVClub.getTotalOrdersCount();
    BigDecimal revenue = ATVClub.getTotalRevenue();
    assertThrows(InsufficientFundsException.class, () -> club.processPaymentByEmail("ivan@example.com"));
    user.addPromo(new PromoCode("OLD", money("10"), LocalDate.now().minusDays(1)));
    assertThrows(PromoCodeExpiredException.class, () -> club.processPaymentByEmail("ivan@example.com"));
    assertThrows(SubscriptionNotFoundException.class, () -> club.processPaymentByEmail("fake@example.com"));
    assertEquals(money("999"), user.getBalance());
    assertEquals(orders, ATVClub.getTotalOrdersCount());
    assertEquals(revenue, ATVClub.getTotalRevenue());
    assertTrue(messages.isEmpty());
  }

  @Test
  void fullDiscountAllowsZeroBalance() throws Exception {
    UserATV user = rental("0");
    user.addPromo(new PromoCode("FREE", money("100"), LocalDate.now()));
    ATVClub club = new ATVClub((message, recipient) -> {});
    club.registerRental("free@example.com", user);
    club.processPaymentByEmail("free@example.com");
    assertEquals(money("0.00"), user.getBalance());
  }

  @Test
  void tariffGearAndPromoAreCombined() throws Exception {
    UserATV user = UserATV.builder()
        .owner("Иван")
        .basePrice(money("1000"))
        .tariff("Спорт")
        .balance(money("5000"))
        .build();
    user.addGear(new ProtectiveGear("Шлем", money("100")), 2);
    user.addGear(new ProtectiveGear("Костюм", money("200")), 2);
    user.addPromo(new PromoCode("SALE10", money("10"), LocalDate.now().plusDays(1)));

    BigDecimal price = user.calculateBillingPrice();

    assertEquals(money("1890.00"), price);
  }

  @Test
  void missingEmailCannotBePaid() {
    NotificationService notifications = (message, recipient) -> fail("Уведомление не ожидается");
    ATVClub club = new ATVClub(notifications);
    String missingEmail = "ghost@example.com";

    assertThrows(SubscriptionNotFoundException.class,
        () -> club.processPaymentByEmail(missingEmail));
  }

  @Test
  void vipFilterUsesStrictThreshold() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> {});
    UserATV below = new UserATV("Обычный", money("500"), money("10000"));
    UserATV boundary = new UserATV("Граница", money("1000"), money("10000"));
    UserATV sport = new UserATV("Спорт", money("1000"), "Спорт", money("10000"));
    CorporateATV company = new CorporateATV("Компания", money("1000"),
        "Стандарт", money("10000"), 2);
    club.registerRental("regular@example.com", below);
    club.registerRental("boundary@example.com", boundary);
    club.registerRental("sport@example.com", sport);
    club.registerRental("company@example.com", company);

    List<ATV> vipClients = club.findVipClients(money("1000"));

    assertEquals(2, vipClients.size());
    assertTrue(vipClients.contains(sport));
    assertTrue(vipClients.contains(company));
    assertFalse(vipClients.contains(below));
    assertFalse(vipClients.contains(boundary));
  }

  @Test
  void forecastRevenueSumsEveryRentalWithoutTakingPayments() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> fail("Аналитика не отправляет уведомления"));
    UserATV standard = rental("5000");
    UserATV sport = new UserATV("Анна", money("1000"), "Спорт", money("5000"));
    CorporateATV company = new CorporateATV("Компания", money("1000"),
        "Стандарт", money("10000"), 2);
    club.registerRental("standard@example.com", standard);
    club.registerRental("sport@example.com", sport);
    club.registerRental("company@example.com", company);
    int ordersBefore = ATVClub.getTotalOrdersCount();
    BigDecimal paidRevenueBefore = ATVClub.getTotalRevenue();

    BigDecimal forecast = club.calculateTotalRevenue();

    assertEquals(0, money("4500").compareTo(forecast));
    assertEquals(money("5000"), standard.getBalance());
    assertEquals(money("5000"), sport.getBalance());
    assertEquals(money("10000"), company.getBalance());
    assertEquals(ordersBefore, ATVClub.getTotalOrdersCount());
    assertEquals(paidRevenueBefore, ATVClub.getTotalRevenue());
  }

  @Test
  void rentalsAreCountedAndGroupedByTariff() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> {});
    UserATV first = rental("5000");
    UserATV second = rental("5000");
    UserATV sport = new UserATV("Анна", money("1000"), "Спорт", money("5000"));
    club.registerRental("first@example.com", first);
    club.registerRental("second@example.com", second);
    club.registerRental("sport@example.com", sport);

    long standardCount = club.countByPlan("Стандарт");
    long monsterCount = club.countByPlan("Monster-Track");
    Map<String, List<ATV>> grouped = club.groupSubscriptionsByPlan();

    assertEquals(2, standardCount);
    assertEquals(0, monsterCount);
    assertEquals(2, grouped.size());
    assertEquals(2, grouped.get("Стандарт").size());
    assertTrue(grouped.get("Стандарт").containsAll(List.of(first, second)));
    assertEquals(List.of(sport), grouped.get("Спорт"));
  }

  @Test
  void emptyDatabaseHasEmptyAnalytics() {
    ATVClub club = new ATVClub((message, recipient) -> {});

    BigDecimal forecast = club.calculateTotalRevenue();
    List<ATV> vipClients = club.findVipClients(money("0"));
    Map<String, List<ATV>> grouped = club.groupSubscriptionsByPlan();
    long count = club.countByPlan("Стандарт");

    assertEquals(0, BigDecimal.ZERO.compareTo(forecast));
    assertTrue(vipClients.isEmpty());
    assertTrue(grouped.isEmpty());
    assertEquals(0, count);
  }

  @Test
  void databaseViewCannotBypassRegistration() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> {});
    UserATV user = rental("5000");
    club.registerRental("ivan@example.com", user);

    Map<String, ATV> database = club.getDatabase();

    assertSame(user, database.get("ivan@example.com"));
    assertThrows(UnsupportedOperationException.class, database::clear);
    assertThrows(UnsupportedOperationException.class,
        () -> database.put("other@example.com", rental("5000")));
    assertEquals(1, club.getRegisteredCount());
  }

  @Test
  void buildersPreserveModelValidation() {
    BigDecimal negativePrice = money("-1");

    assertThrows(InvalidSubscriptionException.class,
        () -> UserATV.builder().owner("Иван").basePrice(negativePrice)
            .tariff("Стандарт").balance(money("5000")).build());
    assertThrows(InvalidSubscriptionException.class,
        () -> UserATV.builder().owner(" ").basePrice(money("1000"))
            .tariff("Стандарт").balance(money("5000")).build());
    assertThrows(InvalidSubscriptionException.class,
        () -> CorporateATV.builder().owner("Компания").basePrice(money("1000"))
            .tariff("Стандарт").balance(money("10000")).activeVehiclesCount(0).build());
  }

  @Test
  void corporateBuilderCreatesRentalWithCorrectEquipmentPrice() {
    CorporateATV company = CorporateATV.builder()
        .owner("Компания")
        .basePrice(money("1000"))
        .tariff("Monster-Track")
        .balance(money("50000"))
        .activeVehiclesCount(5)
        .build();
    company.addGear(new ProtectiveGear("Шлем", money("100")), 2);
    company.addGear(new ProtectiveGear("Костюм", money("200")), 2);

    BigDecimal price = company.calculateBillingPrice();

    assertEquals(money("13500.00"), price);
    assertEquals(5, company.getActiveVehiclesCount());
  }

  @Test
  void expiredPromoStopsAnalyticsWithoutChangingState() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> fail("Аналитика не отправляет уведомления"));
    UserATV user = rental("5000");
    user.addPromo(new PromoCode("OLD", money("10"), LocalDate.now().minusDays(1)));
    club.registerRental("ivan@example.com", user);
    int ordersBefore = ATVClub.getTotalOrdersCount();
    BigDecimal revenueBefore = ATVClub.getTotalRevenue();

    IllegalStateException failure = assertThrows(IllegalStateException.class,
        club::calculateTotalRevenue);

    assertInstanceOf(PromoCodeExpiredException.class, failure.getCause());
    assertEquals(money("5000"), user.getBalance());
    assertEquals(ordersBefore, ATVClub.getTotalOrdersCount());
    assertEquals(revenueBefore, ATVClub.getTotalRevenue());
  }
}
