import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        // TODO: Uncomment the code below to pass the first stage 
	//
	while(true){
         System.out.print("$ ");
	 Scanner sc=new Scanner(System.in);
	 String commond=sc.nextLine();
	 if(commond.startsWith("echo ")){		 
	   System.out.println(commond.substring(5));
# /* ---- 💫 https://github.com/JaKooLit 💫 ---- */  #
	 }else if(commond.equals("exit")){
	 Break;}
	 else{
	 System.out.println(commond + ": command not found");
	 }
	}

    
       }
       }
