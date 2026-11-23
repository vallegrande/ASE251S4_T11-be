package pe.edu.vallegrande.agrimarket.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import pe.edu.vallegrande.agrimarket.model.mongo.Customer;
import pe.edu.vallegrande.agrimarket.model.mongo.GeographicDivision;
import pe.edu.vallegrande.agrimarket.model.mongo.Supplier;
import pe.edu.vallegrande.agrimarket.model.sql.Store;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.relational.core.mapping.Column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeographicDivisionNamingContractTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().findAndAddModules().build();

    @Test
    void customerAndSupplierKeepTheirExistingJsonAndMongoFieldNames() throws Exception {
        GeographicDivision division = GeographicDivision.builder().id(150101L).build();
        Customer customer = Customer.builder().geographicDivision(division).build();
        Supplier supplier = Supplier.builder().geographicDivision(division).build();

        JsonNode customerJson = jsonMapper.valueToTree(customer);
        JsonNode supplierJson = jsonMapper.valueToTree(supplier);

        assertTrue(customerJson.has("ubigeo"));
        assertFalse(customerJson.has("geographicDivision"));
        assertTrue(supplierJson.has("ubigeo"));
        assertFalse(supplierJson.has("geographicDivision"));
        assertEquals("ubigeo", Customer.class.getDeclaredField("geographicDivision")
                .getAnnotation(Field.class).value());
        assertEquals("ubigeo", Supplier.class.getDeclaredField("geographicDivision")
                .getAnnotation(Field.class).value());
    }

    @Test
    void geographicDivisionIdsKeepTheirExistingJsonNamesAndMapToTheSqlColumn() throws Exception {
        CustomerRegistrationRequest registration = jsonMapper.readValue(
                "{\"ubigeoId\":150101}", CustomerRegistrationRequest.class);
        StoreRequest storeRequest = jsonMapper.readValue(
                "{\"ubigeoId\":150101}", StoreRequest.class);
        Store store = Store.builder().geographicDivisionId(150101).build();
        JsonNode storeJson = jsonMapper.valueToTree(store);

        assertEquals(150101L, registration.getGeographicDivisionId());
        assertEquals(150101, storeRequest.getGeographicDivisionId());
        assertTrue(storeJson.has("ubigeoId"));
        assertFalse(storeJson.has("geographicDivisionId"));
        assertEquals("geographic_division_id", Store.class.getDeclaredField("geographicDivisionId")
                .getAnnotation(Column.class).value());
    }
}
