package gov.lgu.hrmis.identity;

import gov.lgu.hrmis.identity.service.AccountOperationException;
import gov.lgu.hrmis.identity.service.PasswordRules;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PasswordRulesTest {
    @Test
    void bcryptByteLimitAndConfirmationAreEnforced() {
        assertThatCode(() -> PasswordRules.validate("a".repeat(72), "a".repeat(72))).doesNotThrowAnyException();
        assertThatThrownBy(() -> PasswordRules.validate("a".repeat(73), "a".repeat(73))).isInstanceOf(AccountOperationException.class);
        assertThatThrownBy(() -> PasswordRules.validate("\u20ac".repeat(25), "\u20ac".repeat(25))).isInstanceOf(AccountOperationException.class);
        assertThatThrownBy(() -> PasswordRules.validate("a".repeat(7), "a".repeat(7))).isInstanceOf(AccountOperationException.class);
        assertThatThrownBy(() -> PasswordRules.validate("valid fictional password", "different confirmation")).isInstanceOf(AccountOperationException.class);
        assertThatThrownBy(() -> PasswordRules.validate(null, null)).isInstanceOf(AccountOperationException.class);
    }
    @Test
    void eightCharactersAreAcceptedWithoutTheFormerFifteenCharacterMinimum() {
        assertThatCode(() -> PasswordRules.validate("test1234", "test1234")).doesNotThrowAnyException();
        assertThatCode(() -> PasswordRules.validate("a".repeat(14), "a".repeat(14))).doesNotThrowAnyException();
    }
}
