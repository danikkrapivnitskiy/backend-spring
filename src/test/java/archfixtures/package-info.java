/**
 * Deliberately rule-breaking classes for {@code ArchitectureRulesBiteTest}. Kept outside
 * {@code com.example.tasks} so Spring and the production ArchUnit scan never see them; the relative
 * package patterns of the rules ({@code ..task.api..} etc.) still match them.
 */
package archfixtures;
