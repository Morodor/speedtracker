package com.speedtracker.data

data class ScientificPaper(
    val id: String,
    val title: String,
    val authorsYear: String,
    val journal: String,
    val category: String,
    val summary: String,
    val url: String
)

object ScientificReferences {
    val papers: List<ScientificPaper> = listOf(
        ScientificPaper(
            id = "hill_1938",
            title = "The heat of shortening and the dynamic constants of muscle",
            authorsYear = "Hill, A. V. (1938)",
            journal = "Proc R Soc Lond B Biol Sci • 126(843):136–195 • DOI: 10.1098/rspb.1938.0050",
            category = "Ley de Hill • Fundamento Fuerza-Velocidad",
            summary = "Estudio clásico (Premio Nobel A. V. Hill) que formula la ecuación hiperbólica fuerza–velocidad del músculo esquelético: a mayor carga externa, menor velocidad máxima de acortamiento. Es la base fisiológica directa de los ejercicios de fuerza tradicional en VBT.",
            url = "https://doi.org/10.1098/rspb.1938.0050"
        ),
        ScientificPaper(
            id = "gonzalez_badillo_2010",
            title = "Movement velocity as a measure of loading intensity in resistance training",
            authorsYear = "González-Badillo & Sánchez-Medina (2010)",
            journal = "Int J Sports Med • PMID: 20180176",
            category = "Ley de Hill • VMP",
            summary = "Estudio fundacional de la relación carga–velocidad (Ley de Hill) usada para estimar el %1RM y definir umbrales mínimos de Velocidad Media Propulsiva (VMP ≈ 0.17 m/s en Press Banca).",
            url = "https://pubmed.ncbi.nlm.nih.gov/20180176/"
        ),
        ScientificPaper(
            id = "sanchez_medina_2011",
            title = "Velocity loss as an indicator of neuromuscular fatigue during resistance training",
            authorsYear = "Sánchez-Medina & González-Badillo (2011)",
            journal = "Med Sci Sports Exerc • PMID: 21311352",
            category = "Fatiga VBT",
            summary = "Valida la pérdida porcentual de velocidad intraserie como indicador objetivo de fatiga neuromuscular y estrés metabólico en entrenamiento de fuerza.",
            url = "https://pubmed.ncbi.nlm.nih.gov/21311352/"
        ),
        ScientificPaper(
            id = "pareja_blanco_2017",
            title = "Effects of velocity loss during resistance training on athletic performance, strength gains and muscle adaptations",
            authorsYear = "Pareja-Blanco et al. (2017)",
            journal = "Scand J Med Sci Sports • PMID: 27038416",
            category = "Fatiga VBT",
            summary = "Demuestra que detener la serie con un 10–20% de pérdida de velocidad optimiza la potencia, fuerza rápida y calidad técnica sin fatiga residual excesiva.",
            url = "https://pubmed.ncbi.nlm.nih.gov/27038416/"
        ),
        ScientificPaper(
            id = "sanchez_medina_2019",
            title = "Velocity- and power-load relationships in the half, parallel and full back squat",
            authorsYear = "Martínez-Cava, Morán-Navarro, Sánchez-Medina et al. (2019)",
            journal = "J Sports Sci • PMID: 30426840",
            category = "Ley de Hill • Sentadilla",
            summary = "Define las curvas carga–velocidad y potencia en sentadilla completa, paralela y media, situando el umbral VMP de 1RM en torno a 0.30–0.32 m/s.",
            url = "https://pubmed.ncbi.nlm.nih.gov/30426840/"
        ),
        ScientificPaper(
            id = "benavides_ubric_2020",
            title = "Analysis of the Load-Velocity Relationship in Deadlift Exercise",
            authorsYear = "Benavides-Ubric et al. (2020)",
            journal = "J Sports Sci Med • PMID: 32874097",
            category = "Ley de Hill • Peso Muerto",
            summary = "Caracteriza el perfil carga–velocidad específico del Peso Muerto desde el suelo y confirma un umbral VMP al 1RM cercano a 0.15 m/s.",
            url = "https://pubmed.ncbi.nlm.nih.gov/32874097/"
        ),
        ScientificPaper(
            id = "nieto_acevedo_2023",
            title = "Should We Use the Men Load-Velocity Profile for Women in Deadlift and Hip Thrust?",
            authorsYear = "Nieto-Acevedo et al. (2023)",
            journal = "Int J Environ Res Public Health • PMID: 36981796",
            category = "Ley de Hill • Hip Thrust",
            summary = "Evalúa el perfil carga–velocidad en Hip Thrust y Peso Muerto, respaldando un umbral VMP al 1RM de ~0.24 m/s para Hip Thrust.",
            url = "https://pubmed.ncbi.nlm.nih.gov/36981796/"
        ),
        ScientificPaper(
            id = "gourgoulis_2009",
            title = "Unsuccessful vs. successful performance in snatch lifts: a kinematic approach",
            authorsYear = "Gourgoulis et al. (2009)",
            journal = "J Strength Cond Res • PMID: 19197201",
            category = "DLP • Arranque",
            summary = "Analiza la cinemática del Arranque (Snatch) y demuestra que los levantamientos exitosos requieren alcanzar picos verticales mínimos ≥ 1.65–1.85 m/s y vector de aceleración estable.",
            url = "https://pubmed.ncbi.nlm.nih.gov/19197201/"
        ),
        ScientificPaper(
            id = "harbili_2012",
            title = "Three-dimensional kinematic analysis of the snatch technique for lifting different barbell weights",
            authorsYear = "Harbili (2012)",
            journal = "J Strength Cond Res • PMID: 22614145",
            category = "DLP • Arranque",
            summary = "Muestra cómo variaciones mínimas de Velocidad Pico (~0.10 m/s) en el segundo tirón modifican la altura máxima de la barra y la ventana técnica de entrada.",
            url = "https://pubmed.ncbi.nlm.nih.gov/22614145/"
        ),
        ScientificPaper(
            id = "nagao_2019",
            title = "A Biomechanical Comparison of Successful and Unsuccessful Snatch Attempts among Elite Male Weightlifters",
            authorsYear = "Nagao et al. (2019)",
            journal = "Sports (Basel) • PMID: 31234453",
            category = "DLP • Arranque",
            summary = "Cuantifica el control del desvío horizontal de la barra (Dx) y la Velocidad Pico vertical en intentos máximos y submáximos de Arranque en campeonatos mundiales.",
            url = "https://pubmed.ncbi.nlm.nih.gov/31234453/"
        ),
        ScientificPaper(
            id = "suchomel_2015",
            title = "Weightlifting pulling derivatives: rationale for implementation and application",
            authorsYear = "Suchomel, Comfort & Stone (2015)",
            journal = "Sports Med • PMID: 25689955",
            category = "DLP • Tirones y Derivados",
            summary = "Establece la base científica de los Derivados del Levantamiento Olímpico (DLP) usando Velocidad Pico (PV) en cargadas, tirones altos, colgantes y desde bloques.",
            url = "https://pubmed.ncbi.nlm.nih.gov/25689955/"
        ),
        ScientificPaper(
            id = "suchomel_2024",
            title = "Can the Velocity of a 1RM Hang Power Clean Be Used to Estimate a 1RM Hang High Pull?",
            authorsYear = "Suchomel et al. (2024)",
            journal = "J Strength Cond Res • PMID: 38900178",
            category = "DLP • Cargada y Tirón Alto",
            summary = "Reporta que el 1RM de Hang Power Clean alcanza una Velocidad Pico promedio de 1.74 ± 0.30 m/s y valida su perfil de velocidad frente al tirón alto.",
            url = "https://pubmed.ncbi.nlm.nih.gov/38900178/"
        ),
        ScientificPaper(
            id = "soriano_2024",
            title = "Kinetics and Kinematics of the Push Press, Push Jerk, and Split Jerk",
            authorsYear = "Soriano et al. (2024)",
            journal = "J Strength Cond Res • PMID: 39072653",
            category = "DLP • Envión y Empujes",
            summary = "Compara la cinética y Velocidad Pico en Push Press, Push Jerk y Split Jerk al 60–90% 1RM, diferenciando sus umbrales de empuje (1.25–1.55 m/s).",
            url = "https://pubmed.ncbi.nlm.nih.gov/39072653/"
        )
    )
}
