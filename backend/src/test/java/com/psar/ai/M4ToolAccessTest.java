package com.psar.ai;

import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.Actor.Capability;
import com.psar.ai.service.tool.Actor.Role;
import com.psar.ai.service.tool.StoreTools;
import com.psar.common.exception.ForbiddenException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.EnumSet;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class M4ToolAccessTest {
    @ParameterizedTest
    @CsvSource({
            "PRODUCTS, find rice, ស្វែងរកផលិតផល rice, ALL",
            "PROMOTIONS, promotions, ប្រូម៉ូសិន, ALL",
            "OWN_ORDERS, my orders, ការបញ្ជាទិញរបស់ខ្ញុំ, CUSTOMER",
            "POINTS, my points, ពិន្ទុរបស់ខ្ញុំ, CUSTOMER",
            "SUBSCRIPTION, my membership, សមាជិកភាពរបស់ខ្ញុំ, CUSTOMER",
            "SALES, sales 2024-01-31 to 2024-02-01, ការលក់ 2024-01-31 ដល់ 2024-02-01, MANAGEMENT",
            "LOW_STOCK, low stock, ស្តុកទាប, MANAGEMENT",
            "PURCHASE_PROPOSAL, propose purchase, ស្នើទិញ, MANAGEMENT"
    })
    void parsedTools_bothLanguages_enforceSameAccess(Capability capability, String en, String km, String group) {
        var permitted = switch (group) {
            case "ALL" -> EnumSet.allOf(Role.class);
            case "CUSTOMER" -> EnumSet.of(Role.CUSTOMER);
            case "MANAGEMENT" -> EnumSet.of(Role.ADMIN, Role.MANAGER);
            default -> throw new IllegalArgumentException(group);
        };
        String args = capability == Capability.PURCHASE_PROPOSAL
                ? " 00000000-0000-4000-8000-000000000015 00000000-0000-4000-8000-000000000016 5" : "";
        for (String command : List.of(en, km)) {
            var request = StoreTools.parse(command + args);
            assertThat(request).as(command).isNotNull();
            assertThat(request.capability()).isEqualTo(capability);
            for (Role role : Role.values()) {
                var actor = new Actor(1, role);
                if (permitted.contains(role)) request.authorize(actor);
                else assertThatThrownBy(() -> request.authorize(actor)).isInstanceOf(ForbiddenException.class);
            }
        }
    }
}
