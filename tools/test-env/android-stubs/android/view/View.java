package android.view; import android.content.Context;
public class View { public interface OnApplyWindowInsetsListener { WindowInsets onApplyWindowInsets(View v, WindowInsets i); } public View(Context c){} public void setBackgroundColor(int c){} public void setPadding(int a,int b,int c,int d){} public void setOnApplyWindowInsetsListener(OnApplyWindowInsetsListener l){} }
