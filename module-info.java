/**
 * FoundationsF25
 * <p> Opens the main </p>
 */

module FoundationsF25 {
	requires javafx.controls;
	requires java.sql;
	
	opens applicationMain to javafx.graphics, javafx.fxml;
}
