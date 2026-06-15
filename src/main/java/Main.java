import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        

	while(true){
         System.out.print("$ ");
	 Scanner sc=new Scanner(System.in);

	 String commond=sc.nextLine();

	 if(commond.startsWith("type ")){
	    if(commond.substring(5).equals("echo") ||commond.substring(5).equals("type") ||commond.substring(5).equals("exit") ){
                 System.out.println(commond.substring(5) + " is a shell builtin");
	    }
            else{
		 	 System.out.println(commond.substring(5) + ": command not found");
		 }
	 }
	 else if(commond.startsWith("echo ")){

	       System.out.println(commond.substring(5));

	 }
	 else if(commond.equals("exit")){
	       break;
	 }

	 else{

	 System.out.println(commond + ": command not found");
	 }

	}

    
       }
       }
