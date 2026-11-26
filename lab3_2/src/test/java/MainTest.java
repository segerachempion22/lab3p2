import static org.junit.jupiter.api.Assertions.*;

import billing.ATVClub;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import model.ATV;
import model.CorporateATV;
import org.junit.jupiter.api.Test;

class MainTest {
  @Test
  void generatorRegistersFiftyValidUniqueClientsThatCanPay() throws Exception {
    List<String> recipients = new ArrayList<>();
    ATVClub club = new ATVClub((message, recipient) -> recipients.add(recipient));
    int orders = ATVClub.getTotalOrdersCount();
    BigDecimal paidRevenue = ATVClub.getTotalRevenue();

    Main.generateTestUsers(club, 50);

    assertEquals(50, club.getDatabase().size());
    assertEquals(10, club.getDatabase().values().stream().filter(CorporateATV.class::isInstance).count());
    assertTrue(club.getDatabase().values().stream().allMatch(rental -> !rental.getOwner().isBlank()));
    assertTrue(club.getDatabase().values().stream()
        .allMatch(rental -> rental.getAppliedGear().size() >= 1 && rental.getAppliedGear().size() <= 3));
    assertEquals(50, club.groupSubscriptionsByPlan().values().stream().mapToInt(List::size).sum());
    BigDecimal expected = BigDecimal.ZERO;
    for (String email : club.getDatabase().keySet()) {
      ATV rental = club.findRental(email);
      expected = expected.add(rental.calculateBillingPrice());
      club.processPaymentByEmail(email);
    }
    assertEquals(0, expected.compareTo(club.calculateTotalRevenue()));
    assertEquals(orders + 50, ATVClub.getTotalOrdersCount());
    assertEquals(paidRevenue.add(expected), ATVClub.getTotalRevenue());
    assertEquals(50, recipients.stream().distinct().count());
  }

  @Test
  void generatorValidatesArgumentsAndSupportsEmptyBatch() throws Exception {
    ATVClub club = new ATVClub((message, recipient) -> fail("Уведомление не ожидается"));

    Main.generateTestUsers(club, 0);

    assertEquals(0, club.getRegisteredCount());
    assertThrows(IllegalArgumentException.class, () -> Main.generateTestUsers(club, -1));
    assertThrows(IllegalArgumentException.class, () -> Main.generateTestUsers(null, 1));
    assertEquals(0, club.getRegisteredCount());
  }
}
