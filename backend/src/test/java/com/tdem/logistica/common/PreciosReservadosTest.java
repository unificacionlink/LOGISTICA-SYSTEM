package com.tdem.logistica.common;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** DEC-L132: el total que ven solicitante y aprobador no permite despejar un precio. */
class PreciosReservadosTest {

	private static List<BigDecimal> importes(String... v) {
		return Stream.of(v).map(BigDecimal::new).toList();
	}

	@Test
	void soloDaElTotalRedondeadoDeVariosProductosYaEnviados() {
		List<BigDecimal> cinco = importes("100", "90", "80", "70", "5.50");
		assertEquals(0, new BigDecimal("400").compareTo(PreciosReservados.totalProtegido(cinco, true)));
		assertNull(PreciosReservados.totalProtegido(cinco, false), "editable: se podria probar con cantidades");
		assertNull(PreciosReservados.totalProtegido(importes("100", "90", "80", "70"), true), "pocos productos");
		assertNull(PreciosReservados.totalProtegido(importes("900", "10", "10", "10", "10"), true), "uno domina");
		assertNull(PreciosReservados.totalProtegido(List.of(), true));
		List<BigDecimal> conVacios = new ArrayList<>(importes("100", "90", "80", "70"));
		conVacios.add(null);
		conVacios.add(BigDecimal.ZERO);
		assertNull(PreciosReservados.totalProtegido(conVacios, true), "lo que no tiene precio no cuenta");
	}
}
