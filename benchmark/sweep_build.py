"""Create an isolated test jar. Never use the lesson-ID convention in the demo app."""
from pathlib import Path
from zipfile import ZipFile
from shutil import copyfile
import subprocess

target = Path('target')
root = target / 'sweep'
root.mkdir(exist_ok=True)
original = target/'rally-1.0.0.jar'
copyfile(original,target/'sweep.jar')
with ZipFile(original) as z:
    for path in z.namelist():
        if path.startswith('BOOT-INF/lib/spring-') and path.endswith('.jar'):
            z.extract(path,root)

p = Path('src/main/java/cn/rally/component/batch/ReservationBatchCoordinator.java')
source = p.read_text(encoding='utf8')
needle = 'tail.users.size()>=limit'
assert source.count(needle)==1
source = source.replace(needle,'tail.users.size()>=lesson%100')
source = source.replace('this.bookings=bookings;', 'this.bookings=bookings; System.out.println("SWEEP active");')
(root/p.name).write_text(source,encoding='utf8')
out = root/'BOOT-INF/classes'
out.mkdir(parents=True,exist_ok=True)
import os
classpath = os.pathsep.join(['target/classes',str(root/'BOOT-INF/lib/*')])
subprocess.run(['javac','--release','17','-encoding','UTF-8','-cp',classpath,'-d',str(out),str(root/p.name)],check=True)
subprocess.run(['jar','uf','target/sweep.jar','-C',str(root),'BOOT-INF/classes/cn/rally/component/batch/ReservationBatchCoordinator.class'],check=True)
