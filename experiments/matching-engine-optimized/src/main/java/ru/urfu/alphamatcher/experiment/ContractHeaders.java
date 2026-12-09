package ru.urfu.alphamatcher.experiment;

/** Bounded nominal grammar before an explicit number, never arbitrary prose. */
final class ContractHeaders {
    static final String MODIFIER = "(?:процентного|беспроцентного|целевого|краткосрочного|долгосрочного|потребительского|коммерческого|финансовой|операционной|финансового|операционного|возмездного|безвозмездного)";
    static final String SUBJECT = "(?:займа|поручительства|залога|услуг|поставки|аренды|лизинга|комиссии|страхования|обслуживания|купли-продажи|оказания +услуг|об +оказании +услуг|на +оказание +услуг|на +обучение|обучения|на +поставку|о +поставке|на +выполнение +работ|подряда|кредита)";
    static final String TYPE = "(?:(?:" + MODIFIER + " +){0,3}" + SUBJECT + ")";
    private ContractHeaders() { }
}
