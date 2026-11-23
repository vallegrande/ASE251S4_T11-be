package pe.edu.vallegrande.agrimarket.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class StoreRequest {

    @NotBlank
    @Size(max = 150)
    private String storeName;

    @Size(max = 255)
    private String address;

    @Size(max = 50)
    private String phone;

    @Positive
    @JsonProperty("ubigeoId")
    private Integer geographicDivisionId;
}
