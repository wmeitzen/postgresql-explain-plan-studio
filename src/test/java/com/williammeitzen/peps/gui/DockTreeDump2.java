package com.williammeitzen.peps.gui;
import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import javax.swing.AbstractButton;
import javax.swing.JFrame;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import com.williammeitzen.peps.PostgreSQLExplainPlanStudio;
import bibliothek.gui.dock.common.DefaultSingleCDockable;
import bibliothek.gui.dock.themes.basic.BasicDockTitle;
import bibliothek.gui.dock.themes.basic.BasicDockableDisplayer;
public final class DockTreeDump2 {
  public static void main(String[] a) throws Exception {
    new Thread(() -> PostgreSQLExplainPlanStudio.main(new String[0]), "peps").start();
    Robot r = new Robot(); Window w=null;
    for(int i=0;i<60&&w==null;i++){r.delay(500); for(Window x:Window.getWindows()) if(x.isShowing()&&x instanceof JFrame f&&f.getTitle()!=null&&f.getTitle().contains("PostgreSQL Explain Plan Studio")) w=x;}
    if(w==null){System.out.println("NO");System.exit(2);} Window win=w;
    SwingUtilities.invokeAndWait(()->{((JFrame)win).setBounds(40,40,1280,820);win.toFront();}); r.delay(800);
    JTree tree=find(win,JTree.class);
    SwingUtilities.invokeAndWait(()->{DefaultMutableTreeNode root=(DefaultMutableTreeNode)tree.getModel().getRoot(); tree.setSelectionPath(findPlan(root,"all_cellline_view (copy 2) (json)",new TreePath(root)));});
    r.delay(800);
    AbstractButton ex=null; for(AbstractButton b:collect(win,AbstractButton.class)) if("Execute".equals(b.getText())&&b.isShowing()){ex=b;break;}
    Point p=ex.getLocationOnScreen(); r.mouseMove(p.x+8,p.y+8); r.mousePress(InputEvent.BUTTON1_DOWN_MASK); r.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
    System.out.println("EXECUTE");
    DiagramDockingPanel d=null; for(int i=0;i<40;i++){r.delay(500); d=findShowing(win,DiagramDockingPanel.class); if(d!=null&&d.getHeight()>200) break;}
    DiagramDockingPanel diagram=d;
    r.delay(2000);
    SwingUtilities.invokeAndWait(() -> { try { dumpDeep(diagram); } catch (Exception ex2) { ex2.printStackTrace(); } });
    r.delay(60000); r.delay(60000);
    System.exit(0);
  }
  static void dumpDeep(DiagramDockingPanel d) throws Exception {
    DefaultSingleCDockable g=(DefaultSingleCDockable)field(d,"graphDockable");
    DefaultSingleCDockable pr=(DefaultSingleCDockable)field(d,"propertiesDockable");
    ArrayList<BasicDockTitle> titles=new ArrayList<>();
    ArrayList<BasicDockableDisplayer> displayers=new ArrayList<>();
    collect(d, BasicDockTitle.class, titles);
    collect(d, BasicDockableDisplayer.class, displayers);
    long showingTitles=titles.stream().filter(t->t.isShowing()&&t.getHeight()>0).count();
    System.out.println("want="+field(d,"wantProperties")+" graphVis="+g.isVisible()+" propsVis="+pr.isVisible()
      +" titles="+titles.size()+" showingTitles="+showingTitles+" displayers="+displayers.size());
    for(int i=0;i<displayers.size();i++){
      BasicDockableDisplayer disp=displayers.get(i);
      System.out.println("D"+i+" "+disp.getWidth()+"x"+disp.getHeight()+" children="+disp.getComponentCount()
        +" title="+disp.getTitle());
      for(Component c:disp.getComponents()) System.out.println("  child "+c.getClass().getSimpleName()+" "+c.getWidth()+"x"+c.getHeight());
    }
  }
  static Object field(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
  @SuppressWarnings("unchecked") static <T> T find(Container r,Class<T> t){ if(t.isInstance(r)) return (T)r; for(Component c:r.getComponents()) if(c instanceof Container x){T f=find(x,t); if(f!=null) return f;} return null;}
  static <T> T findShowing(Container r,Class<T> t){ for(T x:collectList(r,t)) if(x instanceof Component c&&c.isShowing()) return x; return null;}
  @SuppressWarnings("unchecked") static <T> void collect(Container r,Class<T> t,java.util.List<T> o){ if(t.isInstance(r)) o.add((T)r); for(Component c:r.getComponents()) if(c instanceof Container x) collect(x,t,o);}
  @SuppressWarnings("unchecked") static <T> java.util.List<T> collectList(Container r,Class<T> t){ ArrayList<T> o=new ArrayList<>(); collect(r,t,o); return o;}
  @SuppressWarnings("unchecked") static <T> java.util.List<T> collect(Container r,Class<T> t){ return collectList(r,t);}
  static TreePath findPlan(DefaultMutableTreeNode n,String e,TreePath p){ Object u=n.getUserObject(); if(u instanceof PlansTreeNode pt&&pt.isPlan()&&e.equals(pt.getName())) return p; for(int i=0;i<n.getChildCount();i++){ DefaultMutableTreeNode ch=(DefaultMutableTreeNode)n.getChildAt(i); TreePath f=findPlan(ch,e,p.pathByAddingChild(ch)); if(f!=null) return f;} return null;}
}

